// JNI bridge between Noskel and llama.cpp. One model and one conversation in memory at a time.
#include <android/log.h>
#include <jni.h>
#include <sched.h>
#include <unistd.h>

#include <atomic>
#include <cmath>
#include <memory>
#include <mutex>
#include <set>
#include <string>
#include <thread>
#include <vector>

#include "chat.h"
#include "common.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "gguf.h"
#include "llama.h"
#include "mtmd-helper.h"
#include "mtmd.h"
#include "sampling.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "noskel", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "noskel", __VA_ARGS__)

namespace {

constexpr int BATCH = 256;

// What the context already holds: one entry per text token, one per image.
struct Item {
    int64_t   id;  // token id, or a hash with the high bit set for images
    llama_pos pos;
    llama_pos n;
    int       media = -1;  // index into Prompt::media
    bool operator==(const Item & o) const { return id == o.id && pos == o.pos; }
};

struct Prompt {
    std::vector<Item>                     items;
    mtmd::input_chunks                    chunks;
    std::vector<const mtmd_input_chunk *> media;
};

struct Engine {
    llama_model *             model  = nullptr;
    llama_context *           ctx    = nullptr;
    mtmd_context *            vision = nullptr;
    ggml_threadpool_t         pool   = nullptr;
    int64_t                   fast   = 0;  // cores worth using
    int64_t                   mine   = 0;  // the ones the pool runs on
    int                       spare  = 0;  // cores left to other apps that were getting in the way
    common_chat_templates_ptr chat;
    std::vector<Item>         past;
    // Models with recurrent layers cannot drop their last tokens, so the state is saved before every reply.
    std::vector<uint8_t> saved;
    size_t               saved_items = 0;
} e;

std::mutex        lock;
std::atomic<bool> stop{false};
std::string       error;

std::string str(JNIEnv * env, jstring s) {
    if (!s) return "";
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string  out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

// Java strings reach C++ as real UTF-8 through byte arrays; JNI's own "UTF" breaks emoji.
std::string str(JNIEnv * env, jbyteArray a) {
    if (!a) return "";
    std::string out(env->GetArrayLength(a), 0);
    env->GetByteArrayRegion(a, 0, (jsize) out.size(), (jbyte *) out.data());
    return out;
}

jbyteArray bytes(JNIEnv * env, const std::string & s) {
    jbyteArray a = env->NewByteArray((jsize) s.size());
    env->SetByteArrayRegion(a, 0, (jsize) s.size(), (const jbyte *) s.data());
    return a;
}

// Length of s without a trailing character that is still incomplete.
size_t whole_utf8(const std::string & s) {
    size_t i = s.size(), back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = s[--i];
        ++back;
        if ((c & 0xC0) == 0x80) continue;
        size_t need = c >= 0xF0 ? 4 : c >= 0xE0 ? 3 : c >= 0xC0 ? 2 : 1;
        return need > back ? i : s.size();
    }
    return s.size();
}

void forget() {
    if (e.ctx) llama_memory_clear(llama_get_memory(e.ctx), true);
    e.past.clear();
    e.saved.clear();
    e.saved_items = 0;
}

void unload() {
    if (e.vision) mtmd_free(e.vision);
    if (e.ctx) llama_free(e.ctx);
    if (e.pool) {
        auto * reg  = ggml_backend_dev_backend_reg(ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU));
        auto * free = (decltype(ggml_threadpool_free) *) ggml_backend_reg_get_proc_address(reg, "ggml_threadpool_free");
        if (free) free(e.pool);
    }
    e.chat.reset();
    if (e.model) llama_model_free(e.model);
    e = Engine();
}

// Android takes cores away from an app when the screen turns off or it goes to the background. The threads wait for each
// other thousands of times per token, so one more thread than cores makes everything a hundred times slower.
void settle() {
    cpu_set_t set;
    if (sched_getaffinity(getpid(), sizeof set, &set) != 0) return;
    int64_t allowed = 0;
    for (int i = 0; i < 64; i++) if (CPU_ISSET(i, &set)) allowed |= 1LL << i;
    int64_t cores = __builtin_popcountll(e.fast & allowed) >= 2 ? e.fast & allowed : allowed;
    for (int i = 0; i < e.spare && __builtin_popcountll(cores) > 2; i++) cores &= cores - 1;
    if (cores == e.mine || cores == 0) return;
    const int threads = __builtin_popcountll(cores);
    auto      tp      = ggml_threadpool_params_default(threads);
    tp.poll           = 0;  // spinning between tokens only heats the phone up
    tp.strict_cpu     = false;
    for (int i = 0; i < 64; i++) tp.cpumask[i] = (cores >> i) & 1;
    auto * reg    = ggml_backend_dev_backend_reg(ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU));
    auto * create = (decltype(ggml_threadpool_new) *) ggml_backend_reg_get_proc_address(reg, "ggml_threadpool_new");
    auto * free   = (decltype(ggml_threadpool_free) *) ggml_backend_reg_get_proc_address(reg, "ggml_threadpool_free");
    auto   pool   = create ? create(&tp) : nullptr;
    if (!pool) return;
    llama_attach_threadpool(e.ctx, pool, pool);
    llama_set_n_threads(e.ctx, threads, threads);
    if (e.pool) free(e.pool);
    e.pool = pool;
    e.mine = cores;
    LOGI("%d threads on cores %llx", threads, (long long) cores);
}

common_chat_params render(const std::vector<common_chat_msg> & messages, bool think) {
    common_chat_templates_inputs in;
    in.messages         = messages;
    in.use_jinja        = true;
    in.enable_thinking  = think;
    in.reasoning_format = COMMON_REASONING_FORMAT_DEEPSEEK;
    return common_chat_templates_apply(e.chat.get(), in);
}

bool tokenize(const common_chat_prompt & text, const std::vector<std::string> & images, Prompt & out) {
    const auto *                 vocab  = llama_model_get_vocab(e.model);
    const std::string            marker = e.vision ? mtmd_get_marker(e.vision) : "";
    std::vector<mtmd_input_text> texts;
    std::vector<mtmd::bitmap>    bitmaps;
    std::vector<std::string>     pieces;
    std::vector<int>             kind;  // 0 template, 1 typed by the user, 2 image
    for (const auto & part : text.parts) {
        std::string rest = part.text;
        if (part.is_media() && !marker.empty()) {
            for (size_t at; (at = rest.find(marker)) != std::string::npos; rest = rest.substr(at + marker.size())) {
                if (at > 0) pieces.push_back(rest.substr(0, at)), kind.push_back(0);
                pieces.emplace_back(), kind.push_back(2);
            }
        }
        if (!rest.empty()) pieces.push_back(rest), kind.push_back(part.is_input() ? 1 : 0);
    }
    llama_pos pos = 0;
    auto      add = [&](const std::vector<llama_token> & tokens) {
        for (auto t : tokens) out.items.push_back({t, pos++, 1});
    };
    if (images.empty()) {
        for (size_t i = 0; i < pieces.size(); i++) add(common_tokenize(vocab, pieces[i], i == 0, kind[i] == 0));
        return true;
    }

    texts.reserve(pieces.size());
    std::vector<mtmd_input_part> parts;
    size_t                       image = 0;
    for (size_t i = 0; i < pieces.size(); i++) {
        if (kind[i] == 2) {
            if (image >= images.size()) return false;
            auto w = mtmd_helper_bitmap_init_from_file(e.vision, images[image++].c_str(), false, mtmd_helper_init_opt_default());
            if (!w.bitmap) return false;
            bitmaps.emplace_back(w.bitmap);
            parts.push_back({nullptr, w.bitmap});
        } else {
            texts.push_back({pieces[i].data(), pieces[i].size(), false, kind[i] == 0});
            parts.push_back({&texts.back(), nullptr});
        }
    }
    std::vector<const mtmd_input_part *> refs;
    for (auto & p : parts) refs.push_back(&p);
    out.chunks.ptr.reset(mtmd_input_chunks_init());
    if (mtmd_tokenize_from_parts(e.vision, out.chunks.ptr.get(), refs.data(), refs.size(), true) != 0) return false;
    image = 0;
    for (size_t i = 0; i < mtmd_input_chunks_size(out.chunks.ptr.get()); i++) {
        const auto * chunk = mtmd_input_chunks_get(out.chunks.ptr.get(), i);
        if (mtmd_input_chunk_get_type(chunk) == MTMD_INPUT_CHUNK_TYPE_TEXT) {
            size_t       n = 0;
            const auto * t = mtmd_input_chunk_get_tokens_text(chunk, &n);
            add({t, t + n});
        } else {
            // A large picture can be split into several chunks: number them so that each one is its own entry.
            const auto hash = (int64_t) (std::hash<std::string>()(images[std::min(image, images.size() - 1)]) >> 2);
            const auto n    = mtmd_input_chunk_get_n_pos(chunk);
            out.items.push_back({(hash + (int64_t) i) | (1LL << 62), pos, n, (int) out.media.size()});
            out.media.push_back(chunk);
            pos += n;
            image++;
        }
    }
    return true;
}

// Runs items [from, to) through the model and records them. Returns false when stopped or failed.
bool feed(const Prompt & p, size_t from, size_t to) {
    common_batch batch(e.ctx);
    for (size_t i = from; i < to;) {
        if (stop) return false;
        if (p.items[i].media >= 0) {
            llama_pos next = 0;
            if (mtmd_helper_eval_chunk_single(e.vision, e.ctx, p.media[p.items[i].media], p.items[i].pos, 0, BATCH, false, &next) != 0) {
                error = "image";
                return false;
            }
            e.past.push_back(p.items[i++]);
            continue;
        }
        settle();
        batch.clear();
        const size_t start = i;
        for (; i < to && batch.size() < BATCH && p.items[i].media < 0; i++) {
            batch.add((llama_token) p.items[i].id, p.items[i].pos, 0, i + 1 == p.items.size());
        }
        const int r = llama_process(e.ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get());
        if (r != 0) {
            if (r != 2) error = "decode " + std::to_string(r);
            return false;
        }
        e.past.insert(e.past.end(), p.items.begin() + start, p.items.begin() + i);
    }
    return true;
}

// Keeps as much of the previous turn as the new prompt shares with it.
size_t reuse(const Prompt & p) {
    size_t same = 0;
    while (same < e.past.size() && same + 1 < p.items.size() && e.past[same] == p.items[same]) same++;
    if (same == e.past.size()) return same;
    auto * mem = llama_get_memory(e.ctx);
    if (same > 0 && llama_memory_seq_rm(mem, 0, p.items[same].pos, -1)) {
        e.past.resize(same);
        return same;
    }
    if (e.saved_items > 0 && e.saved_items <= same) {
        const auto pos = p.items[e.saved_items].pos;
        if (llama_state_seq_set_data_ext(e.ctx, e.saved.data(), e.saved.size(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) > 0 &&
            llama_memory_seq_rm(mem, 0, pos, -1)) {
            e.past.resize(e.saved_items);
            return e.saved_items;
        }
    }
    forget();
    return 0;
}

void save() {
    const auto size = llama_state_seq_get_size_ext(e.ctx, 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY);
    e.saved.resize(size);
    e.saved_items = llama_state_seq_get_data_ext(e.ctx, e.saved.data(), size, 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) > 0 ? e.past.size() : 0;
}

// Gemma's small models keep a large table that is only looked up, a few rows per token: it can stay on disk.
bool has_lookup_table(const std::string & path) {
    gguf_init_params gp{true, nullptr};
    auto *           g     = gguf_init_from_file(path.c_str(), gp);
    const bool       found = g && gguf_find_tensor(g, "per_layer_token_embd.weight") >= 0;
    if (g) gguf_free(g);
    return found;
}

double seconds(int64_t since) { return (ggml_time_us() - since) / 1e6; }

}  // namespace

extern "C" {

JNIEXPORT void JNICALL Java_app_noskel_Native_init(JNIEnv * env, jobject, jstring dir) {
    auto log = [](ggml_log_level level, const char * text, void *) {
        if (level == GGML_LOG_LEVEL_ERROR || level == GGML_LOG_LEVEL_WARN) LOGE("%s", text);
    };
    llama_log_set(log, nullptr);
    mtmd_helper_log_set(log, nullptr);
    ggml_backend_load_all_from_path(str(env, dir).c_str());
    llama_backend_init();
    LOGI("%s", llama_print_system_info());
}

}  // extern "C"

static jstring load(JNIEnv * env, jstring path, jstring mmproj, jint n_ctx, jint threads, jlong cores, jobject progress) {
    unload();
    e.fast = cores;
    stop   = false;

    struct Progress {
        JNIEnv *  env;
        jobject   target;
        jmethodID call;
    } p{env, progress, env->GetMethodID(env->GetObjectClass(progress), "on", "(F)V")};

    auto mp                        = llama_model_default_params();
    mp.n_gpu_layers                = 0;
    mp.load_mode                   = LLAMA_LOAD_MODE_NONE;  // mapping the file would keep a second copy of the repacked weights
    mp.lazy_mode                   = has_lookup_table(str(env, path)) ? LLAMA_LAZY_MODE_ON : LLAMA_LAZY_MODE_OFF;
    mp.progress_callback_user_data = &p;
    mp.progress_callback           = [](float v, void * u) {
        auto * p = (Progress *) u;
        p->env->CallVoidMethod(p->target, p->call, v);
        return !stop.load();
    };
    e.model = llama_model_load_from_file(str(env, path).c_str(), mp);
    if (!e.model) return unload(), env->NewStringUTF(stop ? "stopped" : "model");

    auto cp            = llama_context_default_params();
    cp.n_ctx           = std::min<uint32_t>(n_ctx, llama_model_n_ctx_train(e.model));
    cp.n_batch         = BATCH;
    cp.n_ubatch        = BATCH;
    cp.n_threads       = threads;
    cp.n_threads_batch = threads;
    cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
    cp.type_k          = GGML_TYPE_Q8_0;
    cp.type_v          = GGML_TYPE_F16;
    cp.abort_callback  = [](void *) { return stop.load(); };
    e.ctx              = llama_init_from_model(e.model, cp);
    if (!e.ctx) {
        cp.type_k = GGML_TYPE_F16;
        e.ctx     = llama_init_from_model(e.model, cp);
    }
    if (!e.ctx) return unload(), env->NewStringUTF("memory");

    settle();

    e.chat = common_chat_templates_init(e.model, "");

    const auto eyes = str(env, mmproj);
    if (!eyes.empty()) {
        auto vp             = mtmd_context_params_default();
        vp.use_gpu          = false;
        vp.n_threads        = std::max(1, threads - 1);
        vp.warmup           = false;
        vp.image_max_tokens = 280;  // more detail than this takes a phone minutes, not seconds
        e.vision            = mtmd_init_from_file(eyes.c_str(), e.model, vp);
        if (!e.vision) LOGE("no vision: %s", eyes.c_str());
    }
    return nullptr;
}

extern "C" {

// Returns null when the model is ready, or the reason it is not. Model files come from strangers: a broken one must not
// take the app down with it.
JNIEXPORT jstring JNICALL Java_app_noskel_Native_load(JNIEnv * env, jobject, jstring path, jstring mmproj, jint n_ctx, jint threads,
                                                      jlong cores, jobject progress) {
    std::lock_guard<std::mutex> hold(lock);
    try {
        return load(env, path, mmproj, n_ctx, threads, cores, progress);
    } catch (const std::exception & x) {
        LOGE("load: %s", x.what());
    } catch (...) {
        LOGE("load: unknown error");
    }
    unload();
    return env->NewStringUTF("model");
}

JNIEXPORT void JNICALL Java_app_noskel_Native_unload(JNIEnv *, jobject) {
    stop = true;
    std::lock_guard<std::mutex> hold(lock);
    unload();
}

JNIEXPORT void JNICALL Java_app_noskel_Native_stop(JNIEnv *, jobject) { stop = true; }

JNIEXPORT jboolean JNICALL Java_app_noskel_Native_sees(JNIEnv *, jobject) { return e.vision && mtmd_support_vision(e.vision); }

JNIEXPORT jboolean JNICALL Java_app_noskel_Native_thinks(JNIEnv *, jobject) {
    return e.chat && common_chat_templates_support_enable_thinking(e.chat.get());
}

// Speed of the loaded model: {prompt tokens per second, reply tokens per second}.
JNIEXPORT jfloatArray JNICALL Java_app_noskel_Native_bench(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> hold(lock);
    float                       out[2] = {0, 0};
    stop                               = false;
    if (e.ctx) try {
        forget();
        settle();
        const auto   token = llama_vocab_bos(llama_model_get_vocab(e.model)) >= 0 ? llama_vocab_bos(llama_model_get_vocab(e.model)) : 1;
        common_batch batch(e.ctx);
        for (int i = 0; i < 128; i++) batch.add(token, i, 0, i == 127);
        // The first pass is always slow: it touches the weights for the first time and wakes the cores up.
        llama_process(e.ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get());
        llama_memory_clear(llama_get_memory(e.ctx), true);
        auto t = ggml_time_us();
        if (llama_process(e.ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get()) == 0) {
            out[0] = 128 / seconds(t);
            t      = ggml_time_us();
            int n  = 0;
            for (; n < 24 && seconds(t) < 6; n++) {
                batch.clear();
                batch.add(token, 128 + n, 0, true);
                if (llama_process(e.ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) break;
            }
            out[1] = n / seconds(t);
        }
        forget();
    } catch (const std::exception & x) {
        LOGE("bench: %s", x.what());
        forget();
    }
    auto a = env->NewFloatArray(2);
    env->SetFloatArrayRegion(a, 0, 2, out);
    return a;
}

// Memory read speed in GB/s with one thread per given core: generation speed on a phone is mostly this.
JNIEXPORT jfloat JNICALL Java_app_noskel_Native_bandwidth(JNIEnv *, jobject, jlong cores) {
    constexpr size_t          SIZE = 48u << 20;
    std::vector<int>          ids;
    std::vector<std::thread>  threads;
    std::atomic<uint64_t>     sink{0};
    std::atomic<int>          ready{0};
    std::atomic<bool>         go{false};
    std::atomic<uint64_t>     read{0};
    for (int i = 0; i < 64; i++) if ((cores >> i) & 1) ids.push_back(i);
    for (int id : ids) threads.emplace_back([&, id] {
        cpu_set_t set;
        CPU_ZERO(&set);
        CPU_SET(id, &set);
        sched_setaffinity(0, sizeof set, &set);
        std::vector<uint64_t> data(SIZE / 8, (uint64_t) id + 1);
        ready++;
        while (!go) std::this_thread::yield();
        uint64_t   sum = 0, n = 0;
        const auto t   = ggml_time_us();
        while (seconds(t) < .6) {
            for (size_t i = 0; i < data.size(); i += 8)
                sum += data[i] + data[i + 1] + data[i + 2] + data[i + 3] + data[i + 4] + data[i + 5] + data[i + 6] + data[i + 7];
            data[n % data.size()] = sum;  // keeps the compiler from folding the passes together
            n++;
        }
        sink += sum;
        read += (uint64_t) (n * SIZE / seconds(t));
    });
    while (ready < (int) ids.size()) std::this_thread::yield();
    go = true;
    for (auto & t : threads) t.join();
    return sink == 42 ? 0.f : (float) (read / 1e9);
}

// Writes a reply. Returns {prompt tokens, seconds reading, reply tokens, seconds writing, context used, context size}, or null on error.
JNIEXPORT jfloatArray JNICALL Java_app_noskel_Native_generate(JNIEnv * env, jobject, jobjectArray roles, jobjectArray texts, jobjectArray pictures,
                                                              jboolean think, jfloat temperature, jint max_tokens, jobject listener) {
    std::lock_guard<std::mutex> hold(lock);
    stop    = false;
    e.spare = 0;
    error.clear();
    if (!e.ctx) return error = "no model", nullptr;
    const auto call = env->GetMethodID(env->GetObjectClass(listener), "on", "([B[BI)V");

    std::vector<common_chat_msg> messages;
    std::vector<std::string>     paths;
    for (jsize i = 0; i < env->GetArrayLength(roles); i++) {
        auto            role = (jstring) env->GetObjectArrayElement(roles, i);
        auto            text = (jbyteArray) env->GetObjectArrayElement(texts, i);
        auto            pic  = (jstring) env->GetObjectArrayElement(pictures, i);
        common_chat_msg m;
        m.role = str(env, role);
        if (pic && e.vision) {
            m.content_parts.push_back({"media_marker", mtmd_get_marker(e.vision), ""});
            m.content_parts.push_back({"text", str(env, text), ""});
            paths.push_back(str(env, pic));
        } else {
            m.content = str(env, text);
            paths.emplace_back();
        }
        messages.push_back(std::move(m));
        env->DeleteLocalRef(role), env->DeleteLocalRef(text), env->DeleteLocalRef(pic);
    }

    try {
        const size_t       room = llama_n_ctx(e.ctx);
        const size_t       want = std::min<size_t>(max_tokens, room / 3);
        common_chat_params cp;
        std::unique_ptr<Prompt> held;
        // When the conversation no longer fits, its oldest messages are left out, never the instructions.
        for (;;) {
            std::vector<std::string> images;
            for (auto & p : paths) if (!p.empty()) images.push_back(p);
            cp     = render(messages, think);
            held = std::make_unique<Prompt>();
            auto & prompt = *held;
            if (!tokenize(cp.prompt, images, prompt)) return error = "image", nullptr;
            const auto & last = prompt.items.back();
            if ((size_t) (last.pos + last.n) + want <= room) break;
            const size_t first = messages[0].role == "system" ? 1 : 0;
            if (messages.size() - first <= 1) return error = "long", nullptr;
            do {
                messages.erase(messages.begin() + first);
                paths.erase(paths.begin() + first);
            } while (messages.size() - first > 1 && messages[first].role != "user");
        }

        const Prompt & prompt = *held;
        const auto *   vocab  = llama_model_get_vocab(e.model);
        auto           t      = ggml_time_us();
        const size_t kept  = reuse(prompt);
        const size_t tail  = common_tokenize(vocab, cp.generation_prompt, false, true).size();
        const size_t body  = std::max(kept, prompt.items.size() > tail ? prompt.items.size() - tail : 0);
        bool         ok    = feed(prompt, kept, body);
        if (ok && body > kept) save();
        ok                = ok && feed(prompt, body, prompt.items.size());
        const float read  = seconds(t);
        if (!ok) {
            forget();
            if (!error.empty()) return nullptr;
        }

        std::set<llama_token> shown;
        for (const auto & text : cp.preserved_tokens) {
            const auto ids = common_tokenize(vocab, text, false, true);
            if (ids.size() == 1) shown.insert(ids[0]);
        }
        common_params_sampling sp;
        sp.temp = temperature;
        common_sampler_ptr        sampler(common_sampler_init(e.model, sp));
        common_chat_parser_params pp(cp);
        pp.parser = cp.parser;
        pp.generation_prompt = common_chat_input_tokenize(vocab, cp.generation_prompt);  // its tags are only recognised as tokens
        common_chat_input reply;
        std::string       content, reasoning;
        auto              parse = [&](bool partial) {
            common_chat_input whole = reply;
            const size_t      n     = partial ? whole_utf8(whole.text) : whole.text.size();
            whole.text.resize(n), whole.tokens.resize(n);
            try {
                auto m    = common_chat_parse(whole, partial, pp);
                content   = m.content;
                reasoning = m.reasoning_content;
            } catch (const std::exception &) {
                if (!partial && content.empty() && reasoning.empty()) content = whole.text;
            }
        };
        auto send = [&](int n) {
            auto a = bytes(env, content), b = bytes(env, reasoning);
            env->CallVoidMethod(listener, call, a, b, n);
            env->DeleteLocalRef(a), env->DeleteLocalRef(b);
        };

        common_batch batch(e.ctx);
        llama_pos    pos = prompt.items.back().pos + prompt.items.back().n;
        int          n   = 0;
        double       spent[3] = {0, 0, 0};  // choosing, parsing and computing each token
        double       best     = 1e9;
        int          slow     = 0;
        t                = ggml_time_us();
        while (ok && !stop && n < (int) want) {
            auto       mark  = ggml_time_us();
            const auto token = common_sampler_sample(sampler.get(), e.ctx, -1);
            common_sampler_accept(sampler.get(), token, true);
            spent[0] += seconds(mark);
            mark = ggml_time_us();
            if (llama_vocab_is_eog(vocab, token)) break;
            reply.append(common_token_to_piece(e.ctx, token, shown.count(token) > 0), token);
            n++;
            bool done = false;
            for (const auto & s : cp.additional_stops) {
                const auto at = reply.text.find(s, reply.text.size() > s.size() + 32 ? reply.text.size() - s.size() - 32 : 0);
                if (at != std::string::npos) reply.text.resize(at), reply.tokens.resize(at), done = true;
            }
            parse(true);
            send(n);
            spent[1] += seconds(mark);
            if (done) break;
            mark = ggml_time_us();
            settle();
            batch.clear();
            batch.add(token, pos, 0, true);
            if (llama_process(e.ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
                forget();
                break;
            }
            const double took = seconds(mark);
            spent[2] += took;
            best = std::min(best, took);
            // Far slower than it can be, twice in a row: something else wants one of these cores.
            slow = took > 6 * best ? slow + 1 : 0;
            if (slow == 2) e.spare++, slow = 0;
            e.past.push_back({token, pos++, 1});
        }
        const float wrote = seconds(t);
        LOGI("%d tokens in %.1f s: choosing %.2f, parsing %.2f, computing %.2f", n, wrote, spent[0], spent[1], spent[2]);
        parse(false);
        send(n);

        const float out[6] = {(float) (prompt.items.size() - kept), read, (float) n, wrote, (float) pos, (float) room};
        auto        a      = env->NewFloatArray(6);
        env->SetFloatArrayRegion(a, 0, 6, out);
        return a;
    } catch (const std::exception & x) {
        LOGE("generate: %s", x.what());
        forget();
        error = x.what();
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL Java_app_noskel_Native_error(JNIEnv * env, jobject) { return env->NewStringUTF(error.c_str()); }

}  // extern "C"
