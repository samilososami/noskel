package app.noskel.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.noskel.AppModel
import app.noskel.R
import app.noskel.Screen
import java.util.Locale

/** Speech in and out with what the phone already has. It prefers recognition that never leaves the phone. */
class Voice(private val context: Context, private val languages: () -> Set<String>) {
    var listening by mutableStateOf(false)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    /** The message being read aloud; 0 in a spoken conversation. */
    var reading by mutableStateOf<Long?>(null)
        private set
    private var ears: SpeechRecognizer? = null
    private var finished: (() -> Unit)? = null
    private var ready = false
    private val mouth: TextToSpeech = TextToSpeech(context) { ready = it == TextToSpeech.SUCCESS }

    init {
        mouth.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) { if (id == "last") context.mainExecutor.execute { reading = null; finished?.also { finished = null }?.invoke() } }
            @Deprecated("Deprecated in Java") override fun onError(id: String) = onDone("last")
        })
    }

    private fun language(): String {
        val phone = Locale.getDefault()
        return if (phone.language in languages() || languages().isEmpty()) phone.toLanguageTag() else languages().first()
    }

    fun available() = SpeechRecognizer.isRecognitionAvailable(context)

    /** [partial] gets the text while the person speaks; [done] what was understood, possibly nothing. */
    fun listen(partial: (String) -> Unit, done: (String) -> Unit) {
        quiet()
        hush()
        if (!available()) return
        val local = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        start(local, partial, done)
    }

    private fun start(local: Boolean, partial: (String) -> Unit, done: (String) -> Unit) {
        val r = if (local && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
        ears = r
        listening = true
        r.setRecognitionListener(object : RecognitionListener {
            fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            override fun onPartialResults(b: Bundle?) { text(b).let { if (it.isNotEmpty()) partial(it) } }
            override fun onResults(b: Bundle?) { end(); done(text(b)) }
            override fun onError(error: Int) {
                end()
                // The on-device recogniser may not have this language yet: the phone's usual one does.
                if (local && error in listOf(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) start(false, partial, done) else done("")
            }
            override fun onRmsChanged(db: Float) { level = ((db + 2) / 12).coerceIn(0f, 1f) }
            override fun onReadyForSpeech(b: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(b: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(type: Int, b: Bundle?) = Unit
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language())
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
    }

    private fun end() { ears?.destroy(); ears = null; listening = false; level = 0f }

    /** Stops listening. */
    fun hush() { ears?.cancel(); end() }

    fun read(id: Long, text: String, then: () -> Unit = {}) {
        hush()
        quiet()
        val plain = text.replace(Regex("```.*?```", RegexOption.DOT_MATCHES_ALL), " ").replace(Regex("[*_`#>|]"), "").trim()
        if (!ready || plain.isEmpty()) return then()
        mouth.language = Locale.forLanguageTag(language())
        reading = id
        finished = then
        val parts = plain.chunked(TextToSpeech.getMaxSpeechInputLength() - 1)
        parts.forEachIndexed { i, p -> mouth.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) "last" else "$i") }
    }

    /** Stops speaking. */
    fun quiet() { finished = null; reading = null; if (ready) mouth.stop() }

    fun close() { hush(); mouth.shutdown() }
}

/** A conversation without touching the phone: it listens, thinks, answers aloud and listens again. */
@Composable
fun VoiceScreen(app: AppModel, voice: Voice) {
    var heard by remember { mutableStateOf("") }
    var allowed by remember { mutableStateOf<Boolean?>(null) }
    var turn by remember { mutableStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val view = LocalView.current
    val here = remember { booleanArrayOf(true) }
    fun leave() { app.stop(); app.screen = Screen.CHAT }
    BackHandler(onBack = ::leave)
    LaunchedEffect(Unit) { ask.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { here[0] = false; view.keepScreenOn = false; voice.hush(); voice.quiet() }
    }
    LaunchedEffect(allowed, turn) {
        if (allowed == true && app.live == null) voice.listen({ heard = it }) { said ->
            heard = said
            if (said.isNotBlank()) app.send(said) { answer -> if (here[0]) voice.read(0, answer) { heard = ""; turn++ } }
        }
    }
    val live = app.live
    val size by animateFloatAsState(if (voice.listening) 1f + voice.level * .22f else 1f, spring(stiffness = 300f), label = "level")
    Column(Modifier.fillMaxSize().background(Ground).safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f), Alignment.Center) { Logo(190.dp, Modifier.scale(size), busy = live != null || voice.reading != null) }
        T(stringResource(when {
            allowed == false -> R.string.voice_denied
            !voice.available() -> R.string.voice_missing
            voice.listening -> R.string.listening
            live != null -> R.string.thinking
            voice.reading != null -> R.string.speaking
            else -> R.string.voice_tap
        }), style = Heading, align = TextAlign.Center)
        T(live?.text?.takeLast(400)?.ifBlank { heard } ?: heard, Modifier.fillMaxWidth().heightIn(96.dp, 160.dp).verticalScroll(rememberScrollState()).padding(top = 12.dp), type(17.sp, 25.sp), Dim, align = TextAlign.Center)
        Row(Modifier.padding(top = 20.dp)) {
            Glyphed(Icons.Close, stringResource(R.string.close), Modifier.padding(end = 28.dp), 24.dp, 64.dp, Glyph, Raised, onClick = ::leave)
            val idle = !voice.listening && live == null && voice.reading == null
            Glyphed(if (idle) Icons.Mic else Icons.Stop, stringResource(if (idle) R.string.dictate else R.string.stop), Modifier, 26.dp, 64.dp, Ground, White) {
                if (idle) { heard = ""; if (allowed == true) turn++ else ask.launch(Manifest.permission.RECORD_AUDIO) } else { app.stop(); voice.hush(); voice.quiet() }
            }
        }
    }
}
