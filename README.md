<p align="center"><img src="art/banner.png" alt="Noskel. An AI that lives in your phone." width="100%"></p>

Noskel is a free chat app for Android that runs the AI on the phone itself. There is no account, no server and no subscription: it connects once to download a model, and after that it works in airplane mode.

The first time you open it, it measures your phone, asks what you want to use it for, and picks the model that suits both.

**[Download the latest APK](https://github.com/samilososami/noskel/releases/latest)** · Android 10 or later · 64-bit ARM · 4 GB of memory or more

<p align="center">
  <img src="art/screens.png" alt="Choosing what to use Noskel for, choosing between a standard and an abliterated model, and a conversation" width="100%">
</p>

## What it does

- **Finds your model.** It reads the processor, memory and storage, measures how fast the memory really is, and checks every candidate against Hugging Face. Then it recommends one and estimates its speed before you download anything.
- **Standard or abliterated.** Every model comes in two versions: as its makers published it, or changed so that it hardly ever refuses. The app explains the difference and you choose.
- **Chats like you would expect.** Streaming answers, Markdown, code blocks, images on models that can see, optional reasoning, and history that stays on the phone.
- **Listens and speaks.** Dictate a message, have an answer read aloud, or hold a whole conversation by voice, using the phone's own speech services.
- **Any GGUF model.** Besides the ones below, you can search all of Hugging Face from the app.

Noskel is conversational for now. Tools and agents come later.

## Install

1. Download the APK from [Releases](https://github.com/samilososami/noskel/releases/latest) on your phone and open it.
2. Allow your browser to install apps if Android asks.
3. Follow the set-up. Use Wi-Fi: models weigh between 0.5 and 15 GB.

## Models

| Model | By | Download | Sees images | Reasoning | Standard | Abliterated |
|---|---|---|---|---|---|---|
| Qwen3.5 0.8B | Alibaba | 0.8 GB | yes | optional | [unsloth](https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF) | [mradermacher](https://huggingface.co/mradermacher/Huihui-Qwen3.5-0.8B-abliterated-GGUF) |
| Qwen3.5 2B | Alibaba | 1.2 GB | yes | optional | [unsloth](https://huggingface.co/unsloth/Qwen3.5-2B-GGUF) | [mradermacher](https://huggingface.co/mradermacher/Huihui-Qwen3.5-2B-abliterated-GGUF) |
| Qwen3.5 4B | Alibaba | 2.6 GB | yes | optional | [unsloth](https://huggingface.co/unsloth/Qwen3.5-4B-GGUF) | [mradermacher](https://huggingface.co/mradermacher/Huihui-Qwen3.5-4B-abliterated-GGUF) |
| Qwen3.5 9B | Alibaba | 5.4 GB | yes | optional | [unsloth](https://huggingface.co/unsloth/Qwen3.5-9B-GGUF) | [mradermacher](https://huggingface.co/mradermacher/Huihui-Qwen3.5-9B-abliterated-GGUF) |
| Gemma 4 E2B | Google | 3.0 GB | yes | optional | [unsloth](https://huggingface.co/unsloth/gemma-4-E2B-it-GGUF) | [llmfan46](https://huggingface.co/llmfan46/gemma-4-E2B-it-ultra-uncensored-heretic-GGUF) |
| Gemma 4 E4B | Google | 4.8 GB | yes | optional | [unsloth](https://huggingface.co/unsloth/gemma-4-E4B-it-GGUF) | [llmfan46](https://huggingface.co/llmfan46/gemma-4-E4B-it-ultra-uncensored-heretic-GGUF) |
| Gemma 4 26B A4B | Google | 13.6 GB | yes | optional | [unsloth](https://huggingface.co/unsloth/gemma-4-26B-A4B-it-GGUF) | [mradermacher](https://huggingface.co/mradermacher/gemma-4-26B-A4B-it-heretic-GGUF) |
| Ministral 3 3B | Mistral | 2.0 GB | yes | no | [unsloth](https://huggingface.co/unsloth/Ministral-3-3B-Instruct-2512-GGUF) | [Abiray](https://huggingface.co/Abiray/Huihui-Ministral-3B-Instruct-2512-abliterated-GGUF) |
| Ministral 3 8B | Mistral | 4.9 GB | yes | no | [unsloth](https://huggingface.co/unsloth/Ministral-3-8B-Instruct-2512-GGUF) | [mradermacher](https://huggingface.co/mradermacher/Ministral-3-8B-Instruct-2512-BF16-abliterated-GGUF) |
| LFM2.5 24B A2B | Liquid AI | 14.9 GB | no | always | [unsloth](https://huggingface.co/unsloth/LFM2.5-24B-A2B-GGUF) | [AtomicChat](https://huggingface.co/AtomicChat/LFM2.5-24B-A2B-Uncensored-GGUF) |

The list lives in [`models.json`](app/src/main/assets/models.json) and the app reads the newest version from this repository, so models can be added without updating the app.

Each model keeps its own licence. Abliterated models can say false, offensive or dangerous things with total confidence. They are meant for adults, and you are responsible for what you do with their answers.

## Measured on a Galaxy S23 Ultra

Snapdragon 8 Gen 2, 8 GB of memory, Android 17, with the screen off.

| Model | Reads | Writes | Memory used |
|---|---|---|---|
| Gemma 4 E2B (Q4_0) | 80 to 115 tokens/s | 14 to 17 tokens/s | 1.8 GB |
| Qwen3.5 0.8B (Q8_0) | 174 tokens/s | 25 tokens/s | 1.3 GB |

People read at about five tokens per second. You can measure another phone with a debug build, without touching its screen:

```bash
adb shell am instrument -w -r -e model gemma-4-e2b app.noskel.debug/app.noskel.Probe
```

## How the recommendation works

**Speed.** To write each token, the processor has to read every active weight of the model once. So the speed is close to the phone's memory bandwidth divided by the size of the model. Noskel measures the bandwidth with the cores it is going to use. Once a model is installed it measures the real speed and corrects later estimates with it.

**Memory.** A model that barely fits makes Android close everything else, so Noskel only offers what leaves room for the rest of the phone: at most 38% of the memory on an 8 GB phone, more on larger ones. It also checks the free memory before loading a model. Gemma's small models keep almost half of their weights in a table that is only looked up, and that part stays on disk.

**Quality.** Each model has a score for conversation, writing, code, maths, agents, languages and vision. The scores are an editorial reading of the benchmarks published by their makers, useful for ranking models of this size against each other and not for anything else.

The code is in [`Catalog.kt`](app/src/main/java/app/noskel/Catalog.kt), and it is short.

## Privacy

Conversations, images and settings are stored only on the phone and left out of backups. Noskel has no analytics. It connects to Hugging Face to list and download models, and to GitHub to read the model list. Speech uses the recognition and voices installed on your phone; Noskel asks for the offline ones, but some phones may use their maker's service.

## Build

You need JDK 21 and the Android SDK with NDK 28.1.13356709 and CMake 3.22.1.

```bash
git clone --recursive https://github.com/samilososami/noskel
cd noskel
./gradlew assembleRelease
```

Add `-Pemulator` to build for an x86_64 emulator, and run `./gradlew testDebugUnitTest` for the tests. Without a `keystore.properties` file the release APK comes out unsigned.

```
app/src/main/cpp             the bridge to llama.cpp
app/src/main/java/app/noskel device scan, recommender, downloads, storage
  ui/                        set-up, chat, models, settings, voice
tools/catalog.py             rebuilds the model list from Hugging Face
third_party/llama.cpp        the engine, pinned to a release
```

## Credits

Noskel runs on [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT) and uses the [Geist](https://github.com/vercel/geist-font) typeface (OFL). Thanks to the people who publish the models and their quantized versions.

## Licence

[MIT](LICENSE)
