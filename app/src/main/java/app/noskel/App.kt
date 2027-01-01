package app.noskel

import android.app.Application
import android.net.ConnectivityManager
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class NoskelApp : Application() {
    val engine by lazy { Engine(this) }
    val store by lazy { Store(this) }
    val prefs by lazy { Prefs(this) }
    override fun onCreate() {
        super.onCreate()
        DownloadService.channel(this)
    }
}

enum class Screen { SETUP, CHAT, MODELS, SETTINGS, VOICE }

sealed interface Brain {
    data object Empty : Brain
    data class Loading(val fraction: Float) : Brain
    data class Ready(val sees: Boolean, val thinks: Boolean) : Brain
    data class Failed(val reason: String) : Brain
}

/** How far the hardware check has got, line by line. */
data class Scan(val device: Device? = null, val checked: Int = 0, val total: Int = 0, val checking: String = "", val matches: List<Match>? = null)

class AppModel(private val app: Application) : AndroidViewModel(app) {
    private val noskel = app as NoskelApp
    private val engine = noskel.engine
    private val store = noskel.store
    val prefs = noskel.prefs

    var screen by mutableStateOf(if (prefs.installed.isNotEmpty()) Screen.CHAT else Screen.SETUP)
    var wishes by mutableStateOf(prefs.wishes)
    var scan by mutableStateOf(Scan())
    var measured by mutableStateOf<Float?>(null)
    var installed by mutableStateOf(prefs.installed)
    var current by mutableStateOf(installed.find { it.id == prefs.current } ?: installed.firstOrNull())
    var brain by mutableStateOf<Brain>(Brain.Empty)
    var think by mutableStateOf(prefs.think)

    var chats by mutableStateOf(store.chats())
    var chat by mutableStateOf<Long?>(null)
    val messages = mutableStateListOf<Message>()
    /** The reply being written, or null. */
    var live by mutableStateOf<Reply?>(null)
    var problem by mutableStateOf<String?>(null)
    private var loading: Job? = null
    private var writing: Job? = null
    private var sleeping: Job? = null

    init {
        if (screen == Screen.CHAT) wake()
        viewModelScope.launch {
            DownloadService.state.collect { d ->
                if (d?.phase != Phase.DONE) return@collect
                installed = prefs.installed
                current = installed.find { it.id == prefs.current }
                DownloadService.state.value = null
                wake(reload = true)
            }
        }
    }

    // ---- set-up

    fun scan() = viewModelScope.launch {
        prefs.wishes = wishes
        scan = Scan()
        val started = System.currentTimeMillis()
        // A model that has already run on this phone says more about its speed than any test.
        if (prefs.bandwidth == 0f || installed.none { it.speed > 0 }) prefs.bandwidth = withContext(Dispatchers.Default) { List(2) { engine.bandwidth() }.max() }
        scan = Scan(device())
        val models = withContext(Dispatchers.IO) {
            Catalog.fetch(app, wishes.free) { done, total, name -> scan = scan.copy(checked = done, total = total, checking = name) }
        }
        // Long enough to read what was found.
        delay((2600 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
        scan = scan.copy(matches = Recommender.rank(models, scan.device!!, wishes))
    }

    fun device() = Device(Device.name(), Device.chip(), Device.ram(app), Device.disk(app), engine.cores, if (prefs.bandwidth > 0) prefs.bandwidth.toDouble() else 30.0)

    fun noScan() = Scan()

    fun metered() = app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    fun download(m: Match) {
        measured = null
        viewModelScope.launch {
            // The old model leaves memory first: both would not fit.
            engine.unload()
            brain = Brain.Empty
        }
        DownloadService.start(app, m.model.id + if (m.free) "-free" else "", m.model.name, m.free, m.file, m.mmproj, m.memory)
    }

    fun download(file: RemoteFile) {
        DownloadService.start(app, file.repo + "/" + file.name, file.name.removeSuffix(".gguf"), false, file, null, file.bytes + 450_000_000)
    }

    // ---- model

    /** Brings the chosen model into memory if it is not there yet. */
    fun wake(reload: Boolean = false, anyway: Boolean = false) {
        sleeping?.cancel()
        val model = current ?: return
        if (!reload && (brain is Brain.Ready || brain is Brain.Loading)) return
        loading = viewModelScope.launch {
            brain = Brain.Loading(0f)
            if (reload) engine.unload()
            if (!anyway && prefs.loading == model.id) { brain = Brain.Failed("crashed"); return@launch }
            // Android can free some memory by closing other apps, but asking for much more makes the phone unusable.
            if (!anyway && model.memory > Device.freeRam(app) + Device.ram(app) * .15) { brain = Brain.Failed("low"); return@launch }
            prefs.loading = model.id
            val reason = engine.load(model, prefs.context) { brain = Brain.Loading(it) }
            if (reason != null) { prefs.loading = null; brain = Brain.Failed(reason); return@launch }
            if (model.speed == 0f) {
                val speed = engine.bench().second
                installed = prefs.installed.map { if (it.id == model.id) it.copy(speed = speed) else it }
                prefs.installed = installed
                current = installed.find { it.id == model.id }
                measured = speed
                withContext(Dispatchers.IO) { Catalog.bundled(app) }.find { model.id.removeSuffix("-free") == it.id }?.let { m ->
                    val weights = File(model.file).length()
                    if (speed > 0) prefs.bandwidth = Recommender.bandwidth(weights, m.total, m.active, speed.toDouble()).toFloat()
                }
            }
            brain = Brain.Ready(engine.sees(), engine.thinks())
            // Only now: a new model does its first real work while its speed is measured.
            prefs.loading = null
        }
    }

    /** Gives the memory back a while after leaving the app, so that Android does not have to close other ones. */
    fun sleep() {
        sleeping = viewModelScope.launch {
            delay(120_000)
            writing?.join()
            rest()
        }
    }

    fun rest() {
        if (live != null || brain !is Brain.Ready) return
        brain = Brain.Empty
        viewModelScope.launch { engine.unload() }
    }

    fun use(model: Installed) {
        if (model.id == current?.id && brain is Brain.Ready) return
        stop()
        current = model
        prefs.current = model.id
        wake(reload = true)
    }

    fun delete(model: Installed) {
        File(model.file).delete()
        model.mmproj?.let { File(it).delete() }
        prefs.installed = installed.filter { it.id != model.id }
        installed = prefs.installed
        if (current?.id == model.id) viewModelScope.launch {
            engine.unload()
            brain = Brain.Empty
            current = installed.firstOrNull()
            prefs.current = current?.id
            wake()
        }
    }

    fun toggleThinking() { think = !think; prefs.think = think }

    // ---- conversation

    fun open(id: Long?) {
        stop()
        chat = id
        messages.clear()
        if (id != null) messages.addAll(store.messages(id))
        screen = Screen.CHAT
    }

    fun rename(id: Long, title: String) { store.rename(id, title); chats = store.chats() }
    fun forget(id: Long) { store.delete(id); chats = store.chats(); if (chat == id) open(null) }
    fun forgetAll() { chats.forEach { store.delete(it.id) }; chats = emptyList(); open(null) }

    fun send(text: String, picture: Uri? = null, done: (String) -> Unit = {}) {
        if (live != null || (text.isBlank() && picture == null)) return
        live = Reply("", "", 0)
        problem = null
        viewModelScope.launch {
            val file = picture?.let { withContext(Dispatchers.IO) { runCatching { keep(it) }.getOrNull() } }
            val id = chat ?: store.create(text.lineSequence().first().take(60).ifBlank { "…" }).also { chat = it }
            messages += store.add(id, Message(0, true, text.trim(), picture = file))
            chats = store.chats()
            answer(id, done)
        }
    }

    fun again() {
        val id = chat ?: return
        if (live != null) return
        messages.lastOrNull()?.takeIf { !it.user }?.let { store.remove(it.id); messages.removeAt(messages.lastIndex) }
        answer(id)
    }

    private fun answer(id: Long, done: (String) -> Unit = {}) {
        live = Reply("", "", 0)
        problem = null
        wake()
        writing = viewModelScope.launch {
            loading?.join()
            val model = current
            var last = Reply("", "", 0)
            // The smallest models lose the thread much sooner, so they get half the randomness.
            val speed = if (brain is Brain.Ready && model != null) engine.reply(instructions(), messages.filter { it.user || it.text.isNotBlank() }, think || onlyThinks(), prefs.temperature * if (model.bytes < 1_000_000_000) .5f else 1f) {
                last = it
                live = it
            } else null
            live = null
            if (chat != id) return@launch
            if (last.text.isNotBlank() || last.thinking.isNotBlank())
                messages += store.add(id, Message(0, false, last.text.trim(), last.thinking.trim(), speed = speed ?: 0f, model = model?.name ?: ""))
            if (speed == null) problem = if (brain is Brain.Failed) (brain as Brain.Failed).reason else Native.error().ifEmpty { "model" }
            done(last.text)
        }
    }

    private fun onlyThinks() = current?.id?.startsWith("lfm2.5") == true

    fun stop() { if (live != null) engine.stop() }

    private fun instructions(): String {
        val languages = wishes.languages.joinToString { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }
        return "You are Noskel, an AI that runs entirely on the user's phone, without internet. Today is ${DateFormat.getDateInstance(DateFormat.LONG, Locale.ENGLISH).format(Date())}. " +
            "Always answer in the language of the user's last message. The user speaks $languages. Be clear and direct." +
            prefs.instructions.trim().let { if (it.isEmpty()) "" else "\n\n$it" }
    }

    /** A copy the model can read: upright, as JPEG and no larger than it needs. */
    private fun keep(uri: Uri): String {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { d, info, _ ->
            val k = 1024f / maxOf(info.size.width, info.size.height)
            if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val file = File(File(app.filesDir, "pictures").apply { mkdirs() }, "${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return file.path
    }
}
