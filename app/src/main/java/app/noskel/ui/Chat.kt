package app.noskel.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.noskel.AppModel
import app.noskel.Brain
import app.noskel.Chat
import app.noskel.DownloadService
import app.noskel.Message
import app.noskel.R
import app.noskel.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ChatScreen(app: AppModel, voice: Voice) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    fun close(then: () -> Unit) { then(); scope.launch { drawer.close() } }
    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet(Modifier.width(320.dp), drawerContainerColor = Surface) { Drawer(app, ::close) }
    }) {
        Column(Modifier.fillMaxSize().background(Ground).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(10.dp, 6.dp), Arrangement.SpaceBetween) {
                Glyphed(Icons.Menu, stringResource(R.string.open_chats)) { focus.clearFocus(); scope.launch { drawer.open() } }
                Row {
                    Glyphed(Icons.Wave, stringResource(R.string.voice_talk)) { focus.clearFocus(); app.screen = Screen.VOICE }
                    ChatMenu(app)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (app.messages.isEmpty() && app.live == null) Empty(app) else Conversation(app, voice)
            }
            Composer(app, voice)
        }
    }
}

@Composable
private fun ChatMenu(app: AppModel) {
    var open by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val id = app.chat
    Box {
        Glyphed(Icons.More, stringResource(R.string.chat_options)) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Raised, shape = RoundedCornerShape(18.dp)) {
            Entry(Icons.New, R.string.new_chat) { open = false; app.open(null) }
            if (id != null) {
                Entry(Icons.Edit, R.string.rename) { open = false; naming = true }
                Entry(Icons.Trash, R.string.delete_chat) { open = false; app.forget(id) }
            }
        }
    }
    if (naming && id != null) Ask(stringResource(R.string.rename), app.chats.find { it.id == id }?.title ?: "", { naming = false }) { app.rename(id, it) }
}

@Composable
private fun Entry(icon: androidx.compose.ui.graphics.vector.ImageVector, text: Int, onClick: () -> Unit) =
    DropdownMenuItem({ T(stringResource(text), style = type(16.sp, 22.sp)) }, onClick, leadingIcon = { Icon(icon, null, Modifier.size(20.dp), tint = Glyph) })

@Composable
private fun Empty(app: AppModel) = Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    val brain = app.brain
    Logo(64.dp, busy = brain is Brain.Loading)
    T(stringResource(if (brain is Brain.Loading) R.string.waking else R.string.empty_title), Modifier.padding(top = 22.dp), type(24.sp, 30.sp, 500))
    if (brain is Brain.Loading) Box(Modifier.padding(top = 18.dp).width(140.dp)) { Bar(brain.fraction) }
    if (brain is Brain.Failed) Trouble(app, brain.reason)
}

@Composable
private fun Trouble(app: AppModel, reason: String) = Column(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(18.dp)).background(Surface).padding(18.dp)) {
    T(trouble(reason), style = Small)
    Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(20.dp)) {
        val style = type(15.sp, 21.sp, 600)
        if (reason == "low" || reason == "crashed") T(stringResource(R.string.load_anyway), Modifier.clip(CircleShape).clickable { app.problem = null; app.wake(reload = true, anyway = true) }.padding(vertical = 8.dp), style)
        else if (reason != "long") T(stringResource(R.string.retry), Modifier.clip(CircleShape).clickable { if (app.messages.isEmpty()) app.wake(reload = true) else app.again() }.padding(vertical = 8.dp), style)
        T(stringResource(R.string.models), Modifier.clip(CircleShape).clickable { app.screen = Screen.MODELS }.padding(vertical = 8.dp), style, Dim)
    }
}

@Composable
private fun Conversation(app: AppModel, voice: Voice) {
    val live = app.live
    // Laid out from the bottom so that it follows the reply, unless the person scrolls up to read.
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), PaddingValues(20.dp, 16.dp, 20.dp, 12.dp), true, Arrangement.spacedBy(28.dp, Alignment.Top)) {
        app.problem?.let { item("problem") { Trouble(app, it) } }
        if (live != null) item("live") {
            Column(Modifier.fillMaxWidth()) {
                Logo(26.dp, busy = true)
                val brain = app.brain
                if (brain is Brain.Loading) T(stringResource(R.string.waking), Modifier.padding(top = 12.dp), Small, Dim)
                if (live.thinking.isNotBlank()) Thoughts(live.thinking, live.text.isBlank())
                if (live.text.isNotBlank()) Markdown(live.text, Modifier.padding(top = 14.dp))
            }
        }
        items(app.messages.asReversed(), { it.id }) { m ->
            if (m.user) Asked(m) else Answered(app, voice, m, live == null && m === app.messages.last())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Asked(m: Message) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
    val clipboard = LocalClipboardManager.current
    m.picture?.let { path ->
        picture(path)?.let { Image(it, null, Modifier.padding(bottom = 8.dp).widthIn(max = 240.dp).heightIn(max = 300.dp).clip(RoundedCornerShape(22.dp)), contentScale = ContentScale.Fit) }
    }
    if (m.text.isNotEmpty()) Box(Modifier.padding(start = 48.dp).clip(RoundedCornerShape(22.dp)).background(Raised)
        .combinedClickable(onLongClickLabel = stringResource(R.string.copy), onLongClick = { clipboard.setText(AnnotatedString(m.text)) }) {}.padding(17.dp, 10.dp)) { T(m.text, style = type(17.sp, 25.sp)) }
}

@Composable
private fun picture(path: String): ImageBitmap? = produceState<ImageBitmap?>(null, path) {
    value = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(path)?.asImageBitmap() }
}.value

@Composable
private fun Answered(app: AppModel, voice: Voice, m: Message, last: Boolean) = Column(Modifier.fillMaxWidth()) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var open by remember { mutableStateOf(false) }
    if (last) Logo(26.dp, Modifier.padding(bottom = 14.dp))
    if (m.thinking.isNotBlank()) Box(Modifier.padding(bottom = 10.dp)) { Thoughts(m.thinking, false) }
    SelectionContainer { Markdown(m.text) }
    Row(Modifier.offset(x = (-12).dp).padding(top = 6.dp)) {
        @Composable fun small(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, on: () -> Unit) = Glyphed(icon, stringResource(label), size = 18.dp, box = 42.dp, color = Dim, onClick = on)
        small(Icons.Copy, R.string.copy) { clipboard.setText(AnnotatedString(m.text)) }
        if (last) small(Icons.Redo, R.string.again) { app.again() }
        small(if (voice.reading == m.id) Icons.Stop else Icons.Say, if (voice.reading == m.id) R.string.stop else R.string.read_aloud) { if (voice.reading == m.id) voice.quiet() else voice.read(m.id, m.text) }
        small(Icons.Share, R.string.share) {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.text), null))
        }
        Box {
            small(Icons.More, R.string.details) { open = true }
            DropdownMenu(open, { open = false }, containerColor = Raised, shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp, 8.dp)) {
                    T(m.model, style = type(15.sp, 21.sp, 500))
                    T(stringResource(R.string.speed, "%.1f".format(m.speed)), style = Small, color = Dim)
                }
            }
        }
    }
}

@Composable
private fun Thoughts(text: String, running: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.animateContentSize()) {
        Row(Modifier.clip(CircleShape).clickable { open = !open }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            T(stringResource(if (running) R.string.thinking else R.string.thoughts), style = type(15.sp, 21.sp, 500), color = Dim)
            Icon(Icons.Down, null, Modifier.padding(start = 6.dp).size(16.dp), tint = Dim)
        }
        if (open) T(text.trim(), style = Small, color = Dim)
    }
}

@Composable
private fun Composer(app: AppModel, voice: Voice) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var picture by rememberSaveable { mutableStateOf<Uri?>(null) }
    var adding by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val shot = remember { FileProvider.getUriForFile(context, context.packageName + ".files", File(context.cacheDir, "shot.jpg")) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) picture = it }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) picture = shot }
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) voice.listen({ text = it }) { heard -> if (heard.isNotEmpty()) text = heard } }
    val sees = (app.brain as? Brain.Ready)?.sees ?: (app.current?.mmproj != null)

    Column(Modifier.padding(12.dp, 4.dp, 12.dp, 12.dp).clip(RoundedCornerShape(28.dp)).background(Surface).padding(8.dp, 14.dp, 8.dp, 8.dp)) {
        picture?.let { uri ->
            Box(Modifier.padding(start = 10.dp, bottom = 12.dp)) {
                val image by produceState<ImageBitmap?>(null, uri) {
                    value = withContext(Dispatchers.IO) { runCatching { context.contentResolver.loadSmall(uri) }.getOrNull() }
                }
                image?.let { Image(it, null, Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop) }
                Glyphed(Icons.Close, stringResource(R.string.remove), Modifier.align(Alignment.TopEnd).offset(10.dp, (-10).dp), size = 14.dp, box = 28.dp, color = Ground, fill = White) { picture = null }
            }
        }
        BasicTextField(
            text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(28.dp, 160.dp), textStyle = type(17.sp, 25.sp), cursorBrush = SolidColor(White),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            decorationBox = { field -> Box { if (text.isEmpty()) T(stringResource(if (voice.listening) R.string.listening else R.string.write_here), style = type(17.sp, 25.sp), color = Dim); field() } },
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Glyphed(Icons.Plus, stringResource(R.string.add_picture), size = 22.dp, box = 44.dp) { adding = true }
                DropdownMenu(adding, { adding = false }, containerColor = Raised, shape = RoundedCornerShape(18.dp)) {
                    if (sees) {
                        Entry(Icons.Picture, R.string.gallery) { adding = false; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        Entry(Icons.Camera, R.string.camera) { adding = false; camera.launch(shot) }
                    } else T(stringResource(R.string.blind), Modifier.width(250.dp).padding(18.dp, 8.dp), Small, Dim)
                }
            }
            Row(Modifier.weight(1f).clip(CircleShape).clickable(onClickLabel = stringResource(R.string.change_model)) { choosing = true }.heightIn(44.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                T(app.current?.name ?: stringResource(R.string.no_model), Modifier.weight(1f, false), type(15.sp, 20.sp, 500), lines = 1)
                T(stringResource(if (app.think) R.string.mode_think else R.string.mode_phone), Modifier.padding(start = 7.dp), type(15.sp, 20.sp), Dim, 1)
            }
            val ready = text.isNotBlank() || picture != null
            when {
                app.live != null -> Glyphed(Icons.Stop, stringResource(R.string.stop), size = 20.dp, box = 44.dp, color = Ground, fill = White) { app.stop() }
                voice.listening && !ready -> Glyphed(Icons.Stop, stringResource(R.string.stop), size = 20.dp, box = 44.dp, color = Ground, fill = White) { voice.hush() }
                ready -> Glyphed(Icons.Send, stringResource(R.string.send), size = 21.dp, box = 44.dp, color = Ground, fill = White) { voice.hush(); app.send(text, picture); text = ""; picture = null }
                else -> Glyphed(Icons.Mic, stringResource(R.string.dictate), size = 21.dp, box = 44.dp, color = Ground, fill = White) { listen.launch(Manifest.permission.RECORD_AUDIO) }
            }
        }
    }
    if (choosing) ModelSheet(app) { choosing = false }
}

private fun android.content.ContentResolver.loadSmall(uri: Uri): ImageBitmap =
    android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(this, uri)) { d, info, _ ->
        val k = 320f / maxOf(info.size.width, info.size.height)
        if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
    }.asImageBitmap()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(app: AppModel, close: () -> Unit) = ModalBottomSheet(close, containerColor = Surface) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
        for (m in app.installed) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { app.use(m); close() }.padding(8.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T(m.name, style = type(17.sp, 23.sp, 500))
                T(stringResource(if (m.free) R.string.kind_free else R.string.kind_standard) + if (m.speed > 0) ", " + stringResource(R.string.speed, "%.1f".format(m.speed)) else "", style = Small, color = Dim)
            }
            if (m.id == app.current?.id) Icon(Icons.Check, null, Modifier.size(20.dp), tint = White)
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Line)
        val can = (app.brain as? Brain.Ready)?.thinks != false
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(can) { app.toggleThinking() }.padding(8.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                T(stringResource(R.string.think_title), style = type(17.sp, 23.sp, 500), color = if (can) Ink else Dim)
                T(stringResource(if (can) R.string.think_text else R.string.think_cannot), style = Small, color = Dim)
            }
            Toggle(app.think && can, can) { app.toggleThinking() }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { close(); app.screen = Screen.MODELS }.padding(8.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Box, null, Modifier.size(22.dp), tint = Glyph)
            T(stringResource(R.string.manage_models), Modifier.padding(start = 14.dp), type(17.sp, 23.sp))
        }
    }
}

@Composable
fun Toggle(on: Boolean, enabled: Boolean = true, change: () -> Unit) = Switch(on, { change() }, enabled = enabled, colors = SwitchDefaults.colors(
    checkedTrackColor = White, checkedThumbColor = Ground, uncheckedTrackColor = Raised, uncheckedThumbColor = Dim, uncheckedBorderColor = Line,
))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Drawer(app: AppModel, close: (() -> Unit) -> Unit) = Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 12.dp)) {
    val download by DownloadService.state.collectAsStateCompat()
    Row(Modifier.fillMaxWidth().padding(10.dp, 16.dp, 2.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(28.dp)
        T("Noskel", Modifier.weight(1f).padding(start = 12.dp), type(22.sp, 28.sp, 500))
        Glyphed(Icons.New, stringResource(R.string.new_chat), size = 22.dp) { close { app.open(null) } }
    }
    LazyColumn(Modifier.weight(1f)) {
        if (app.chats.isEmpty()) item { T(stringResource(R.string.no_chats), Modifier.padding(10.dp), Small, Dim) }
        items(app.chats, { it.id }) { c -> ChatRow(app, c) { close { app.open(c.id) } } }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Line)
    download?.let { d ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { close { app.screen = Screen.MODELS } }.padding(10.dp, 10.dp)) {
            T(stringResource(R.string.downloading, d.model.name), Modifier.padding(bottom = 8.dp), Small, lines = 1)
            Bar(d.fraction)
        }
    }
    Link(Icons.Box, R.string.models) { close { app.screen = Screen.MODELS } }
    Link(Icons.Settings, R.string.settings) { close { app.screen = Screen.SETTINGS } }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateCompat() = androidx.lifecycle.compose.LocalLifecycleOwner.current.let { owner ->
    produceState(value, this, owner) { collect { value = it } }
}

@Composable
private fun Link(icon: androidx.compose.ui.graphics.vector.ImageVector, text: Int, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(10.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = Glyph)
        T(stringResource(text), Modifier.padding(start = 14.dp), type(17.sp, 23.sp))
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(app: AppModel, c: Chat, open: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    Box {
        T(c.title, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (c.id == app.chat) Raised else Color.Transparent)
            .combinedClickable(onLongClickLabel = stringResource(R.string.chat_options), onLongClick = { menu = true }, onClick = open).padding(12.dp, 12.dp), type(16.sp, 22.sp), lines = 1)
        DropdownMenu(menu, { menu = false }, containerColor = Raised, shape = RoundedCornerShape(18.dp)) {
            Entry(Icons.Edit, R.string.rename) { menu = false; naming = true }
            Entry(Icons.Trash, R.string.delete_chat) { menu = false; app.forget(c.id) }
        }
    }
    if (naming) Ask(stringResource(R.string.rename), c.title, { naming = false }) { app.rename(c.id, it) }
}
