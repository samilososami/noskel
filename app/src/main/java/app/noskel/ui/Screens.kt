package app.noskel.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.noskel.AppModel
import app.noskel.BuildConfig
import app.noskel.Catalog
import app.noskel.Device
import app.noskel.DownloadService
import app.noskel.Match
import app.noskel.Phase
import app.noskel.R
import app.noskel.Recommender
import app.noskel.RemoteFile
import app.noskel.Screen
import app.noskel.size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Sheet(title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().background(Ground).safeDrawingPadding()) {
        Row(Modifier.padding(10.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyphed(Icons.Back, stringResource(R.string.back), onClick = back)
            T(title, Modifier.padding(start = 8.dp), Heading)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp, 10.dp, 20.dp, 32.dp), content = content)
    }
}

@Composable
private fun Section(text: String) = T(text, Modifier.padding(top = 26.dp, bottom = 10.dp), type(15.sp, 21.sp, 500), Dim)

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(22.dp)).background(Surface).padding(18.dp, 16.dp), content = content)

@Composable
private fun Pill(text: String, strong: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
    Box(Modifier.clip(CircleShape).background(if (strong && enabled) White else Raised).clickable(enabled, onClick = onClick).padding(18.dp, 11.dp)) { T(text, style = type(15.sp, 20.sp, 500), color = if (!enabled) Dim else if (strong) Ground else Ink) }

@Composable
fun Ask(title: String, value: String, close: () -> Unit, save: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    AlertDialog(close, { T(stringResource(R.string.save), Modifier.clip(CircleShape).clickable { if (text.isNotBlank()) save(text.trim()); close() }.padding(14.dp, 10.dp), type(16.sp, 22.sp, 600)) }, title = { T(title, style = Heading) }, containerColor = Surface,
        dismissButton = { T(stringResource(R.string.cancel), Modifier.clip(CircleShape).clickable(onClick = close).padding(14.dp, 10.dp), type(16.sp, 22.sp), Dim) },
        text = { Field(text, { text = it }, "") })
}

@Composable
private fun Sure(text: String, yes: String, close: () -> Unit, act: () -> Unit) = AlertDialog(close, { T(yes, Modifier.clip(CircleShape).clickable { act(); close() }.padding(14.dp, 10.dp), type(16.sp, 22.sp, 600)) }, containerColor = Surface,
    dismissButton = { T(stringResource(R.string.cancel), Modifier.clip(CircleShape).clickable(onClick = close).padding(14.dp, 10.dp), type(16.sp, 22.sp), Dim) }, text = { T(text) })

@Composable
private fun Field(value: String, change: (String) -> Unit, hint: String, lines: Int = 1, search: (() -> Unit)? = null) = BasicTextField(
    value, change, Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Raised).padding(16.dp, 14.dp).heightIn(min = (24 * lines).dp), textStyle = type(16.sp, 23.sp), cursorBrush = SolidColor(White), singleLine = lines == 1,
    keyboardOptions = KeyboardOptions(imeAction = if (search != null) ImeAction.Search else ImeAction.Default), keyboardActions = KeyboardActions(onSearch = { search?.invoke() }),
    decorationBox = { field -> Box { if (value.isEmpty()) T(hint, style = type(16.sp, 23.sp), color = Dim); field() } },
)

@Composable
fun ModelsScreen(app: AppModel) = Sheet(stringResource(R.string.models), { app.screen = if (app.installed.isNotEmpty()) Screen.CHAT else Screen.SETUP }) {
    val context = LocalContext.current
    val download by DownloadService.state.collectAsState()
    var deleting by remember { mutableStateOf<app.noskel.Installed?>(null) }
    val device = remember(app.installed) { app.device() }
    var free by rememberSaveable { mutableStateOf(app.wishes.free) }
    val busy = download != null

    download?.let { d ->
        Card {
            T(stringResource(when (d.phase) { Phase.PAUSED -> R.string.download_paused; Phase.FAILED -> R.string.download_failed; Phase.CHECKING -> R.string.download_checking; else -> R.string.downloading }, d.model.name), Modifier.padding(bottom = 12.dp), type(17.sp, 23.sp, 500))
            Bar(d.fraction)
            T(if (d.phase == Phase.FAILED) d.error ?: "" else "${size(d.done)} / ${size(d.total)}", Modifier.padding(top = 10.dp, bottom = 14.dp), Small, Dim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (d.phase == Phase.RUNNING || d.phase == Phase.CHECKING) Pill(stringResource(R.string.pause)) { DownloadService.pause(context) } else Pill(stringResource(R.string.resume), true) { DownloadService.resume(context) }
                Pill(stringResource(R.string.cancel)) { DownloadService.discard(context) }
            }
        }
    }

    if (app.installed.isNotEmpty()) Section(stringResource(R.string.on_phone))
    for (m in app.installed) Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { app.use(m) }) {
                T(m.name, style = type(17.sp, 23.sp, 500))
                T(listOfNotNull(stringResource(if (m.free) R.string.kind_free else R.string.kind_standard), size(m.bytes), if (m.speed > 0) stringResource(R.string.speed, "%.1f".format(m.speed)) else null).joinToString(), style = Small, color = Dim)
            }
            if (m.id == app.current?.id) Icon(Icons.Check, stringResource(R.string.in_use), Modifier.size(20.dp), tint = White)
            Glyphed(Icons.Trash, stringResource(R.string.delete_model), size = 20.dp, box = 44.dp, color = Dim) { deleting = m }
        }
    }
    deleting?.let { m -> Sure(stringResource(R.string.delete_model_sure, m.name, size(m.bytes)), stringResource(R.string.delete), { deleting = null }) { app.delete(m) } }

    Section(stringResource(R.string.for_phone))
    Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        Pill(stringResource(R.string.limits_standard), !free) { free = false }
        Pill(stringResource(R.string.limits_free), free) { free = true }
    }
    var models by remember { mutableStateOf(Catalog.bundled(context)) }
    LaunchedEffect(free) { models = withContext(Dispatchers.IO) { Catalog.fetch(context, free) { _, _, _ -> } } }
    for (m in Recommender.all(models, device, app.wishes.copy(free = free)).sortedBy { if (it.memory > Recommender.limit(device.ram)) it.memory else 0 }) Offer(app, m, device, busy)

    Section(stringResource(R.string.search_title))
    Search(app, device, busy)
    Spacer(Modifier.height(16.dp))
    Pill(stringResource(R.string.setup_again)) { app.scan = app.noScan(); app.screen = Screen.SETUP }
}

@Composable
private fun Offer(app: AppModel, m: Match, device: Device, busy: Boolean) = Card {
    val fits = m.memory <= Recommender.limit(device.ram)
    val have = app.installed.any { it.id == m.model.id + if (m.free) "-free" else "" }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            T(m.model.name, style = type(17.sp, 23.sp, 500), color = if (fits) Ink else Dim)
            T(if (fits) stringResource(R.string.other_line, m.range.first, m.range.second, size(m.download)) else stringResource(R.string.too_big, size(m.memory)), style = Small, color = Dim)
        }
        if (have) T(stringResource(R.string.installed), style = Small, color = Dim)
        else if (fits) Pill(stringResource(R.string.download), enabled = !busy) { app.download(m) }
    }
}

@Composable
private fun Search(app: AppModel, device: Device, busy: Boolean) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Pair<String, Int>>?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf<List<RemoteFile>?>(null) }
    var failed by remember { mutableStateOf(false) }
    fun go() = scope.launch {
        failed = false
        found = withContext(Dispatchers.IO) { runCatching { Catalog.search(query.trim()) }.getOrNull() }
        failed = found == null
    }
    T(stringResource(R.string.search_text), Modifier.padding(bottom = 12.dp), Small, Dim)
    Field(query, { query = it }, stringResource(R.string.search_hint), search = { if (query.isNotBlank()) go() })
    Spacer(Modifier.height(10.dp))
    if (failed) T(stringResource(R.string.offline), style = Small, color = Dim)
    if (found?.isEmpty() == true) T(stringResource(R.string.search_none), style = Small, color = Dim)
    for ((repo, downloads) in found ?: emptyList()) Column(Modifier.fillMaxWidth().clickable {
        open = if (open == repo) null else repo
        files = null
        scope.launch { files = withContext(Dispatchers.IO) { runCatching { Catalog.files(repo).filter { "mmproj" !in it.name && "-of-" !in it.name && "imatrix" !in it.name }.sortedBy { it.bytes } }.getOrDefault(emptyList()) } }
    }.padding(vertical = 12.dp)) {
        T(repo.substringAfter("/"), style = type(16.sp, 22.sp, 500))
        T(repo.substringBefore("/") + ", " + stringResource(R.string.downloads, "%,d".format(downloads)), style = Small, color = Dim)
        if (open == repo) for (f in files ?: emptyList()) {
            val fits = f.bytes + 450_000_000 <= Recommender.limit(device.ram)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    T(f.name.removeSuffix(".gguf"), style = Small, color = if (fits) Ink else Dim)
                    T(if (fits) size(f.bytes) else stringResource(R.string.too_big, size(f.bytes)), style = Small, color = Dim)
                }
                if (fits) Pill(stringResource(R.string.download), enabled = !busy) { app.download(f) }
            }
        }
    }
}

@Composable
fun SettingsScreen(app: AppModel) = Sheet(stringResource(R.string.settings), { app.screen = Screen.CHAT }) {
    val context = LocalContext.current
    val prefs = app.prefs
    var instructions by rememberSaveable { mutableStateOf(prefs.instructions) }
    var temperature by remember { mutableFloatStateOf(prefs.temperature) }
    var size by remember { mutableStateOf(prefs.context) }
    var erasing by remember { mutableStateOf(false) }

    Section(stringResource(R.string.instructions))
    Field(instructions, { instructions = it; prefs.instructions = it }, stringResource(R.string.instructions_hint), 4)

    Section(stringResource(R.string.answers))
    Card {
        T(stringResource(R.string.creativity), style = type(17.sp, 23.sp, 500))
        T(stringResource(R.string.creativity_text), style = Small, color = Dim)
        Slider(temperature, { temperature = it }, valueRange = 0f..1.4f, onValueChangeFinished = { prefs.temperature = temperature },
            colors = SliderDefaults.colors(thumbColor = White, activeTrackColor = White, inactiveTrackColor = Raised))
    }
    Card {
        T(stringResource(R.string.memory), style = type(17.sp, 23.sp, 500))
        T(stringResource(R.string.memory_text), Modifier.padding(bottom = 12.dp), Small, Dim)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((n, label) in listOf(2048 to R.string.memory_short, 4096 to R.string.memory_normal, 8192 to R.string.memory_long))
                Pill(stringResource(label), size == n) { if (size != n) { size = n; prefs.context = n; app.wake(reload = true) } }
        }
    }

    Section(stringResource(R.string.about))
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(34.dp)
            Column(Modifier.padding(start = 14.dp)) {
                T("Noskel ${BuildConfig.VERSION_NAME}", style = type(17.sp, 23.sp, 500))
                T(stringResource(R.string.about_text), style = Small, color = Dim)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 14.dp), color = Line)
        T(stringResource(R.string.source), Modifier.fillMaxWidth().clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/samilososami/noskel"))) }.padding(vertical = 4.dp), type(16.sp, 22.sp))
    }
    Spacer(Modifier.height(10.dp))
    Pill(stringResource(R.string.erase_all)) { erasing = true }
    if (erasing) Sure(stringResource(R.string.erase_all_sure), stringResource(R.string.delete), { erasing = false }) { app.forgetAll() }
}
