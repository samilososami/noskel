package app.noskel

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.URL
import kotlin.concurrent.thread

/**
 * Measures a phone without touching its screen, in the app's own process so that Android can close it if memory runs short:
 * adb shell am instrument -w -e model gemma-4-e2b app.noskel.debug/app.noskel.Probe
 */
class Probe : Instrumentation() {
    private var id = ""
    private var free = false

    override fun onCreate(arguments: Bundle) {
        id = arguments.getString("model", "")
        free = arguments.getString("free") == "true"
        start()
    }

    private fun say(text: String) = sendStatus(0, Bundle().apply { putString("noskel", text) })

    override fun onStart() {
        val app = targetContext
        val lock = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "noskel:probe").apply { acquire(600_000) }
        try { runBlocking { measure(app) } } catch (e: Exception) { say("failed: $e") }
        lock.release()
        finish(Activity.RESULT_OK, Bundle())
    }

    private suspend fun measure(app: Context) {
        val engine = Engine(app)
        say("${Device.chip()}, cores %x, %s of memory, %s free".format(engine.cores, size(Device.ram(app)), size(Device.freeRam(app))))
        val bandwidth = List(3) { engine.bandwidth() }
        say("memory speed $bandwidth GB/s")
        val m = Catalog.bundled(app).find { it.id == id } ?: return
        val file = m.build(free).files.first()
        val need = Recommender.memory(m, file, null)
        say("${m.name}: estimate %.1f tokens per second, %s of memory".format(Recommender.speed(file.bytes, m.total, m.active, bandwidth.max().toDouble()), size(need)))
        if (need * 1.1 > Device.freeRam(app)) return say("not enough free memory, stopping")
        val target = File(app.cacheDir, file.name)
        if (target.length() != file.bytes) URL(file.url).openStream().use { i -> target.outputStream().use { i.copyTo(it, 1 shl 20) } }
        var lowest = Long.MAX_VALUE
        val watch = thread { try { while (true) {
            lowest = minOf(lowest, Device.freeRam(app))
            // Better to lose the measurement than to slow the phone down.
            if (lowest < 450_000_000) { say("memory too low, giving up"); Process.killProcess(Process.myPid()) }
            Thread.sleep(50)
        } } catch (_: InterruptedException) { } }
        val start = System.nanoTime()
        val error = engine.load(Installed(m.id, m.name, target.path, null, free, file.bytes, need), 4096) {}
        say(if (error == null) "loaded in %.1f s".format((System.nanoTime() - start) / 1e9) else "did not load: $error")
        if (error != null) return
        repeat(2) { engine.bench().let { (read, write) -> say("reads %.1f, writes %.1f tokens per second".format(read, write)) } }
        var text = ""
        val speed = engine.reply("You are Noskel.", listOf(Message(1, true, "explica en dos frases por qué el cielo es azul")), false, .3f) { text = it.text }
        say("%.1f tokens per second: %s".format(speed, text.replace("\n", " ")))
        val own = File("/proc/self/status").readLines().filter { it.startsWith("RssAnon") || it.startsWith("RssFile") }.joinToString { it.replace(Regex("\\s+"), " ") }
        watch.interrupt()
        say("$own. Lowest free memory: ${size(lowest)}")
        engine.unload()
    }
}
