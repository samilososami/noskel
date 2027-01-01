package app.noskel

import android.content.Context
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

data class Reply(val text: String, val thinking: String, val tokens: Int)

/** The model in memory. All the native work happens on one thread, in order. */
class Engine(private val context: Context) {
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var started = false
    val cores = Device.fastCores()

    private suspend fun <T> run(block: () -> T): T = withContext(thread) {
        if (!started) { Native.init(context.applicationInfo.nativeLibraryDir); started = true }
        block()
    }

    suspend fun bandwidth(): Float = run { Native.bandwidth(cores) }

    /** Null when it is ready, or a short code with the reason. */
    suspend fun load(model: Installed, contextSize: Int, progress: (Float) -> Unit): String? =
        run { Native.load(model.file, model.mmproj, contextSize, java.lang.Long.bitCount(cores), cores, progress) }

    suspend fun bench(): Pair<Float, Float> = run { Native.bench().let { it[0] to it[1] } }
    suspend fun sees() = run { Native.sees() }
    suspend fun thinks() = run { Native.thinks() }

    /** Tokens per second of the reply, or null if something went wrong: see [Native.error]. */
    suspend fun reply(system: String, messages: List<Message>, think: Boolean, temperature: Float, on: (Reply) -> Unit): Float? = run {
        val roles = arrayOf("system", *messages.map { if (it.user) "user" else "assistant" }.toTypedArray())
        val texts = arrayOf(system.toByteArray(), *messages.map { it.text.toByteArray() }.toTypedArray())
        val pictures = arrayOf<String?>(null, *messages.map { it.picture }.toTypedArray())
        Native.generate(roles, texts, pictures, think, temperature, if (think) 4096 else 2048) { text, thinking, n ->
            on(Reply(String(text), String(thinking), n))
        }?.let { if (it[3] > 0) it[2] / it[3] else 0f }
    }

    fun stop() = Native.stop()
    suspend fun unload() { if (started) { Native.stop(); run { Native.unload() } } }
}
