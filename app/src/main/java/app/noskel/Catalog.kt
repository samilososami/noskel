package app.noskel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.exp

enum class Use(val key: String) { CHAT("chat"), PROSE("prose"), CODE("code"), MATH("math"), AGENTS("agents") }
enum class Priority { SPEED, BALANCE, QUALITY }

data class RemoteFile(val repo: String, val name: String, val bytes: Long, val sha256: String?) {
    val url get() = "https://huggingface.co/$repo/resolve/main/" + name.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
}

data class Variant(val repo: String, val files: List<RemoteFile>, val mmproj: RemoteFile?)

data class Model(
    val id: String, val name: String, val maker: String, val license: String,
    val total: Double, val active: Double, val thinking: String, val lookup: Boolean, val languages: List<String>,
    val scores: Map<String, Int>, val standard: Variant, val abliterated: Variant,
) {
    fun build(free: Boolean) = if (free) abliterated else standard
}

/** What the person asked for during the set-up. */
data class Wishes(
    val uses: Set<Use> = setOf(Use.CHAT), val languages: Set<String> = setOf("en"), val vision: Boolean = false,
    val free: Boolean = false, val priority: Priority = Priority.BALANCE,
)

/** One model that fits this phone, with what to expect from it. */
data class Match(val model: Model, val free: Boolean, val file: RemoteFile, val mmproj: RemoteFile?, val speed: Double, val memory: Long, val score: Double, val tight: Boolean) {
    val download get() = file.bytes + (mmproj?.bytes ?: 0)
    /** Before running it the speed is an estimate, so it is always shown as a range. */
    val range get() = Math.round(speed * .8).coerceAtLeast(1) to Math.round(speed * 1.2).coerceAtLeast(2)
}

object Recommender {
    /** Share of the measured memory speed that llama.cpp gets to use. Fitted on a Galaxy S23 Ultra with Qwen3.5 0.8B and Gemma 4 E2B. */
    const val EFFICIENCY = .47
    private const val FIXED = .002
    private const val CACHE = 450e6  // conversation memory, work buffers and the app itself

    /** Tokens per second: each one reads every active weight once, plus a small fixed cost. */
    fun speed(bytes: Long, total: Double, active: Double, bandwidth: Double) = 1 / (bytes * (active / total) / (bandwidth * EFFICIENCY * 1e9) + FIXED)

    /** The memory speed that explains a speed measured with a real model: better than any test. */
    fun bandwidth(bytes: Long, total: Double, active: Double, speed: Double) =
        bytes * (active / total) / ((1 / speed - FIXED).coerceAtLeast(1e-4) * EFFICIENCY * 1e9)

    fun memory(m: Model, file: RemoteFile, eyes: RemoteFile?): Long =
        ((if (m.lookup) file.bytes * m.active / m.total else file.bytes.toDouble()) + (eyes?.bytes ?: 0) + CACHE).toLong()

    /** What a model may take without Android closing everything else, and the most it can take at all. */
    fun comfort(ram: Long) = maxOf(ram * .30, ram - 5.6e9).toLong()
    fun limit(ram: Long) = maxOf(ram * .38, ram - 4.6e9).toLong()

    fun rank(models: List<Model>, device: Device, wishes: Wishes): List<Match> =
        all(models, device, wishes).filter { it.memory <= limit(device.ram) && it.download + 1e9 < device.disk }

    /** Every model that does what was asked, best first, also the ones that do not fit. */
    fun all(models: List<Model>, device: Device, wishes: Wishes): List<Match> = models.mapNotNull { m ->
        val build = m.build(wishes.free)
        if (wishes.vision && build.mmproj == null) return@mapNotNull null
        val eyes = build.mmproj.takeIf { wishes.vision }
        // Files come best first for a phone: the first one that fits comfortably, or else the smallest.
        val file = build.files.firstOrNull { memory(m, it, eyes) <= comfort(device.ram) } ?: build.files.minBy { it.bytes }
        val memory = memory(m, file, eyes)
        val tight = memory > comfort(device.ram)
        val speed = speed(file.bytes, m.total, m.active, device.bandwidth)
        Match(m, wishes.free, file, eyes, speed, memory, score(m, speed, wishes) - if (tight) 8 else 0, tight)
    }.sortedByDescending { it.score }

    private fun score(m: Model, speed: Double, w: Wishes): Double {
        fun s(key: String) = (m.scores[key] ?: 0).toDouble()
        val uses = w.uses.ifEmpty { setOf(Use.CHAT) }.map { s(it.key) }.average()
        var quality = if (w.languages.any { it != "en" }) uses * .7 + s("languages") * .3 else uses
        if (w.vision) quality = quality * .8 + s("vision") * .2
        if (m.languages.isNotEmpty() && w.languages.any { it !in m.languages }) quality *= .7
        // Twelve tokens per second is a comfortable reading pace; beyond that, more speed matters less and less.
        // A model that always thinks writes several times more before answering.
        val pace = 100 * (1 - exp(-speed / (if (m.thinking == "always") 48.0 else 12.0)))
        val share = when (w.priority) { Priority.SPEED -> .55; Priority.BALANCE -> .35; Priority.QUALITY -> .12 }
        return quality * (1 - share) + pace * share
    }
}

object Catalog {
    private const val REMOTE = "https://raw.githubusercontent.com/samilososami/noskel/main/app/src/main/assets/models.json"

    fun bundled(context: Context) = parse(context.assets.open("models.json").bufferedReader().readText())

    /** The newest list, without the files that are gone from Hugging Face or are no longer the ones the list vouches for. */
    fun fetch(context: Context, free: Boolean, progress: (done: Int, total: Int, name: String) -> Unit): List<Model> {
        val models = runCatching { parse(get(REMOTE)) }.getOrElse { bundled(context) }
        return models.mapIndexedNotNull { i, m ->
            progress(i, models.size, m.name)
            val live = runCatching { refresh(m.build(free)) }.getOrElse { m.build(free) }
            live?.let { if (free) m.copy(abliterated = it) else m.copy(standard = it) }
        }.also { progress(models.size, models.size, "") }
    }

    private fun refresh(b: Variant): Variant? {
        val live = files(b.repo).associateBy { it.name }
        fun same(f: RemoteFile) = live[f.name]?.sha256 == f.sha256
        val files = b.files.filter(::same)
        return if (files.isEmpty()) null else Variant(b.repo, files, b.mmproj?.takeIf(::same))
    }

    fun files(repo: String): List<RemoteFile> {
        val list = JSONObject(get("https://huggingface.co/api/models/$repo?blobs=true")).getJSONArray("siblings")
        return list.objects().filter { it.getString("rfilename").endsWith(".gguf") }.map {
            RemoteFile(repo, it.getString("rfilename"), it.optLong("size"), it.optJSONObject("lfs")?.optString("sha256"))
        }
    }

    /** Most downloaded GGUF repositories that match [query]. */
    fun search(query: String): List<Pair<String, Int>> =
        JSONArray(get("https://huggingface.co/api/models?filter=gguf&sort=downloads&limit=25&search=" + URLEncoder.encode(query, "UTF-8")))
            .objects().filter { it.optString("gated", "false") == "false" }.map { it.getString("id") to it.optInt("downloads") }

    fun parse(text: String): List<Model> = JSONObject(text).getJSONArray("models").objects().map { m ->
        fun file(repo: String, f: JSONObject) = RemoteFile(repo, f.getString("file"), f.getLong("bytes"), f.getString("sha256"))
        fun build(key: String) = m.getJSONObject(key).let { b ->
            val repo = b.getString("repo")
            Variant(repo, b.getJSONArray("files").objects().map { file(repo, it) }, b.optJSONObject("mmproj")?.let { file(repo, it) })
        }
        val scores = m.getJSONObject("scores")
        Model(
            m.getString("id"), m.getString("name"), m.getString("maker"), m.getString("license"), m.getDouble("total"), m.getDouble("active"),
            m.getString("thinking"), m.optBoolean("lookup"), m.getJSONArray("languages").let { a -> List(a.length(), a::getString) },
            scores.keys().asSequence().associateWith(scores::getInt), build("standard"), build("abliterated"),
        )
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 12000
        return try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }

    private fun JSONArray.objects() = List(length(), ::getJSONObject)
}
