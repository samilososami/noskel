package app.noskel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class Phase { RUNNING, CHECKING, PAUSED, FAILED, DONE }

data class Download(val model: Installed, val files: List<RemoteFile>, val phase: Phase, val done: Long, val speed: Long = 0, val error: String? = null) {
    val total = files.sumOf { it.bytes }
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** Downloads one model at a time and survives leaving the app. What is already on disk is never downloaded again. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "noskel:download").apply { setReferenceCounted(false) } }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val d = state.value
        // Android demands the notification even when there is nothing left to do.
        ServiceCompat.startForeground(this, ID, progress(d), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (intent?.action == PAUSE || d == null) {
            job?.cancel()
            state.value = d?.takeIf { it.phase == Phase.RUNNING || it.phase == Phase.CHECKING }?.copy(phase = Phase.PAUSED, speed = 0) ?: d
            finish()
        } else if (job?.isActive != true) job = scope.launch { run(d) }
        return START_NOT_STICKY
    }

    private suspend fun run(d: Download) {
        awake.acquire(6 * 3_600_000L)
        try {
            for ((i, file) in d.files.withIndex()) fetch(d, file, d.files.take(i).sumOf { it.bytes })
            val prefs = Prefs(this)
            prefs.installed = prefs.installed.filter { it.id != d.model.id } + d.model
            prefs.current = d.model.id
            state.value = d.copy(phase = Phase.DONE, done = d.total)
            notify(DONE_ID, NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mark).setAutoCancel(true).setContentIntent(open())
                .setContentTitle(getString(R.string.download_ready, d.model.name)).setContentText(getString(R.string.download_ready_text)).build())
        } catch (e: IOException) {
            state.value = state.value?.copy(phase = Phase.FAILED, speed = 0, error = e.message)
        }
        finish()
    }

    private suspend fun fetch(d: Download, file: RemoteFile, before: Long) {
        val target = target(this, file)
        if (target.length() == file.bytes) return
        val part = File(target.path + ".part")
        var failures = 0
        while (part.length() < file.bytes) try {
            val start = part.length()
            val c = URL(file.url).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            if (start > 0) c.setRequestProperty("Range", "bytes=$start-")
            val code = c.responseCode
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            c.inputStream.use { input ->
                FileOutputStream(part, code == 206).use { output ->
                    val buffer = ByteArray(1 shl 20)
                    var have = if (code == 206) start else 0
                    var mark = have
                    var time = System.nanoTime()
                    while (true) {
                        job?.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        have += n
                        failures = 0
                        val passed = System.nanoTime() - time
                        if (passed > 500_000_000) {
                            val next = d.copy(phase = Phase.RUNNING, done = before + have, speed = (have - mark) * 1_000_000_000 / passed)
                            state.value = next
                            notify(ID, progress(next))
                            mark = have
                            time = System.nanoTime()
                        }
                    }
                }
            }
        } catch (e: IOException) {
            // Phones change networks all the time: insist before giving up.
            if (++failures > 6) throw e
            delay(2000L * failures)
        }
        state.value = d.copy(phase = Phase.CHECKING, done = before + file.bytes)
        val intact = file.sha256 == null || sha256(part) == file.sha256
        job?.ensureActive()
        if (!intact) {
            part.delete()
            throw IOException(getString(R.string.download_corrupt))
        }
        if (!part.renameTo(target)) throw IOException(target.path)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { s -> val b = ByteArray(1 shl 20); while (true) { val n = s.read(b); if (n < 0) break; digest.update(b, 0, n) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun progress(d: Download?): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mark).setOnlyAlertOnce(true).setOngoing(true).setSilent(true).setContentIntent(open())
            .setContentTitle(getString(R.string.download_title, d?.model?.name ?: "Noskel"))
        if (d != null) b.setProgress(1000, (d.fraction * 1000).toInt(), false).setContentText("${size(d.done)} / ${size(d.total)}")
            .addAction(0, getString(R.string.pause), PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE))
        return b.build()
    }

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
    private fun notify(id: Int, n: Notification) = getSystemService(NotificationManager::class.java).notify(id, n)

    private fun finish() {
        awake.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15 and later allow six hours of this a day. The file stays and the person can go on. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel()
        state.value = state.value?.copy(phase = Phase.PAUSED, speed = 0)
        finish()
    }

    override fun onDestroy() = scope.cancel()

    companion object {
        const val CHANNEL = "downloads"
        private const val PAUSE = "pause"
        private const val ID = 1
        private const val DONE_ID = 2
        val state = MutableStateFlow<Download?>(null)

        fun channel(context: Context) = context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_DEFAULT))

        /** Its own place for each exact file: two authors can use the same names. Nothing gets here before its hash is checked. */
        fun target(context: Context, file: RemoteFile): File {
            val key = MessageDigest.getInstance("SHA-256").digest("${file.repo}\n${file.name}\n${file.sha256}".toByteArray()).take(8).joinToString("") { "%02x".format(it) }
            return File(File(context.filesDir, "models").apply { mkdirs() }, key + "-" + file.name.substringAfterLast("/"))
        }

        fun start(context: Context, id: String, name: String, free: Boolean, file: RemoteFile, mmproj: RemoteFile?, memory: Long) {
            val files = listOfNotNull(mmproj, file)
            val done = files.sumOf { f -> target(context, f).let { t -> if (t.exists()) t.length() else File(t.path + ".part").length() } }
            state.value = Download(Installed(id, name, target(context, file).path, mmproj?.let { target(context, it).path }, free, files.sumOf { it.bytes }, memory), files, Phase.RUNNING, done)
            context.startForegroundService(Intent(context, DownloadService::class.java))
        }

        fun resume(context: Context) {
            state.value = state.value?.copy(phase = Phase.RUNNING, error = null)
            context.startForegroundService(Intent(context, DownloadService::class.java))
        }

        fun pause(context: Context) { context.startService(Intent(context, DownloadService::class.java).setAction(PAUSE)) }

        fun discard(context: Context) {
            val d = state.value ?: return
            pause(context)
            d.files.forEach { File(target(context, it).path + ".part").delete() }
            state.value = null
        }
    }
}

fun size(bytes: Long): String = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "%d MB".format(bytes / 1_000_000)
