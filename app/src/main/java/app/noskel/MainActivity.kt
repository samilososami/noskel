package app.noskel

import android.content.ComponentCallbacks2
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import app.noskel.ui.ChatScreen
import app.noskel.ui.ModelsScreen
import app.noskel.ui.NoskelTheme
import app.noskel.ui.SettingsScreen
import app.noskel.ui.Setup
import app.noskel.ui.Voice
import app.noskel.ui.VoiceScreen

class MainActivity : ComponentActivity() {
    private val app: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            NoskelTheme {
                val voice = remember { Voice(this) { app.wishes.languages } }
                DisposableEffect(Unit) { onDispose { voice.close() } }
                Crossfade(app.screen, animationSpec = tween(220), label = "screen") {
                    when (it) {
                        Screen.SETUP -> Setup(app)
                        Screen.CHAT -> ChatScreen(app, voice)
                        Screen.MODELS -> ModelsScreen(app)
                        Screen.SETTINGS -> SettingsScreen(app)
                        Screen.VOICE -> VoiceScreen(app, voice)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (DownloadService.state.value == null) app.wake()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) app.sleep()
    }

    /** Short of memory and out of sight: better to let go of the model than to be closed. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) app.rest()
    }
}
