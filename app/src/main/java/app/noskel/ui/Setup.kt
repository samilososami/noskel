package app.noskel.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.noskel.AppModel
import app.noskel.Brain
import app.noskel.Device
import app.noskel.DownloadService
import app.noskel.Match
import app.noskel.Phase
import app.noskel.Priority
import app.noskel.R
import app.noskel.Screen
import app.noskel.Use
import app.noskel.size
import java.util.Locale

private enum class Step { WELCOME, NOTIFY, USES, LANGUAGES, VISION, LIMITS, PRIORITY, SCAN, RESULT, DOWNLOAD }

val LANGUAGES = listOf("es", "en", "ca", "gl", "eu", "fr", "it", "pt", "de", "nl", "pl", "ro", "sv", "el", "ru", "uk", "tr", "ar", "hi", "zh", "ja", "ko", "id", "vi")

@Composable
fun Setup(app: AppModel) {
    val download by DownloadService.state.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(if (download != null) Step.DOWNLOAD.ordinal else 0) }
    // Without a scan there is nothing to show in the last steps: it happens when Android restarts the app half way.
    val at = Step.entries[step].let { if (it == Step.RESULT && app.scan.matches == null) Step.SCAN else it }
    fun go(to: Step) { step = to.ordinal }
    fun next() = go(Step.entries[at.ordinal + 1])
    BackHandler(at != Step.WELCOME && at != Step.DOWNLOAD) { go(if (at == Step.RESULT) Step.PRIORITY else Step.entries[at.ordinal - 1]) }

    Column(Modifier.fillMaxSize().background(Ground).safeDrawingPadding()) {
        val shown by animateFloatAsState(if (at == Step.WELCOME) 0f else at.ordinal / (Step.entries.size - 1f), tween(400), label = "progress")
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (at != Step.WELCOME && at < Step.SCAN || at == Step.RESULT) Glyphed(Icons.Back, stringResource(R.string.back)) { go(if (at == Step.RESULT) Step.PRIORITY else Step.entries[at.ordinal - 1]) }
            else Spacer(Modifier.size(48.dp))
            if (at != Step.WELCOME) Box(Modifier.weight(1f).padding(end = 58.dp, start = 10.dp).height(4.dp).clip(CircleShape).background(Raised)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(shown).clip(CircleShape).background(White))
            }
        }
        AnimatedContent(at, Modifier.weight(1f), transitionSpec = {
            val way = if (targetState > initialState) 1 else -1
            (slideInHorizontally(tween(320)) { it / 6 * way } + fadeIn(tween(320))) togetherWith (slideOutHorizontally(tween(200)) { -it / 8 * way } + fadeOut(tween(160)))
        }, label = "step") { s ->
            when (s) {
                Step.WELCOME -> Welcome(::next)
                Step.NOTIFY -> Notify(::next)
                Step.USES -> Uses(app, ::next)
                Step.LANGUAGES -> Languages(app, ::next)
                Step.VISION -> Vision(app, ::next)
                Step.LIMITS -> Limits(app, ::next)
                Step.PRIORITY -> Priorities(app, ::next)
                Step.SCAN -> Scanning(app) { go(Step.RESULT) }
                Step.RESULT -> Result(app) { go(Step.DOWNLOAD) }
                Step.DOWNLOAD -> Downloading(app) { go(Step.RESULT) }
            }
        }
    }
}

/** One question per screen: it scrolls, and what moves on stays at the bottom. */
@Composable
private fun Page(title: String, text: String? = null, action: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit = {}) = Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        Spacer(Modifier.height(20.dp))
        T(title, style = Title)
        if (text != null) T(text, Modifier.padding(top = 12.dp), color = Dim)
        Spacer(Modifier.height(28.dp))
        content()
        Spacer(Modifier.height(20.dp))
    }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp), Arrangement.spacedBy(6.dp), content = action)
}

@Composable
fun Action(text: String, enabled: Boolean = true, strong: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(if (!strong) Color.Transparent else if (enabled) White else Raised).clickable(enabled, role = Role.Button, onClick = onClick), Alignment.Center,
) { T(text, style = type(17.sp, 22.sp, 500), color = if (!strong) Dim else if (enabled) Ground else Dim) }

@Composable
private fun Choice(title: String, text: String?, on: Boolean, several: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).background(if (on) Raised else Surface).border(1.5.dp, if (on) White else Color.Transparent, shape)
            .then(if (several) Modifier.toggleable(on, role = Role.Checkbox) { onClick() } else Modifier.selectable(on, role = Role.RadioButton, onClick = onClick))
            .heightIn(64.dp).padding(18.dp, 14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            T(title, style = type(17.sp, 23.sp, 500))
            if (text != null) T(text, Modifier.padding(top = 2.dp), Small, Dim)
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.size(24.dp).clip(if (several) RoundedCornerShape(8.dp) else CircleShape).background(if (on) White else Color.Transparent).border(1.5.dp, if (on) White else Dim, if (several) RoundedCornerShape(8.dp) else CircleShape), Alignment.Center) {
            if (on) Icon(Icons.Check, null, Modifier.size(16.dp), tint = Ground)
        }
    }
}

@Composable
private fun Welcome(next: () -> Unit) = Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Logo(168.dp, busy = true) }
    T(stringResource(R.string.welcome_title), style = type(36.sp, 42.sp, 500))
    T(stringResource(R.string.welcome_text), Modifier.padding(top = 12.dp, bottom = 32.dp), color = Dim)
    Action(stringResource(R.string.start), onClick = next)
    T(stringResource(R.string.welcome_note), Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 20.dp), type(13.sp, 18.sp), Dim)
}

@Composable
private fun Notify(next: () -> Unit) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { next() }
    Page(stringResource(R.string.notify_title), stringResource(R.string.notify_text), {
        Action(stringResource(R.string.notify_allow)) { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else next() }
        Action(stringResource(R.string.not_now), strong = false, onClick = next)
    }) {
        // What the notification will look like.
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Surface).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Raised), Alignment.Center) { Logo(24.dp) }
            Column(Modifier.padding(start = 14.dp)) {
                T(stringResource(R.string.download_ready, "Noskel"), style = type(16.sp, 21.sp, 500))
                T(stringResource(R.string.download_ready_text), style = Small, color = Dim)
            }
        }
    }
}

@Composable
private fun Uses(app: AppModel, next: () -> Unit) = Page(stringResource(R.string.uses_title), stringResource(R.string.uses_text), {
    Action(stringResource(R.string.next), app.wishes.uses.isNotEmpty(), onClick = next)
}) {
    for ((use, title, text) in listOf(
        Triple(Use.CHAT, R.string.use_chat, R.string.use_chat_text), Triple(Use.PROSE, R.string.use_prose, R.string.use_prose_text),
        Triple(Use.CODE, R.string.use_code, R.string.use_code_text), Triple(Use.MATH, R.string.use_math, R.string.use_math_text),
        Triple(Use.AGENTS, R.string.use_agents, R.string.use_agents_text),
    )) Choice(stringResource(title), stringResource(text), use in app.wishes.uses, true) { app.wishes = app.wishes.copy(uses = app.wishes.uses.toggle(use)) }
}

private fun <T> Set<T>.toggle(x: T) = if (x in this) this - x else this + x

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Languages(app: AppModel, next: () -> Unit) = Page(stringResource(R.string.languages_title), stringResource(R.string.languages_text), {
    Action(stringResource(R.string.next), app.wishes.languages.isNotEmpty(), onClick = next)
}) {
    val locale = LocalConfiguration.current.locales[0]
    val first = remember { app.wishes.languages }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (code in (first + LANGUAGES).distinct()) {
            val on = code in app.wishes.languages
            Box(Modifier.clip(CircleShape).background(if (on) White else Surface).toggleable(on, role = Role.Checkbox) { app.wishes = app.wishes.copy(languages = app.wishes.languages.toggle(code)) }.padding(18.dp, 12.dp)) {
                T(Locale.forLanguageTag(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }, style = type(16.sp, 22.sp, 500), color = if (on) Ground else Ink)
            }
        }
    }
}

@Composable
private fun Vision(app: AppModel, next: () -> Unit) = Page(stringResource(R.string.vision_title), stringResource(R.string.vision_text), { Action(stringResource(R.string.next), onClick = next) }) {
    Choice(stringResource(R.string.vision_no), stringResource(R.string.vision_no_text), !app.wishes.vision) { app.wishes = app.wishes.copy(vision = false) }
    Choice(stringResource(R.string.vision_yes), stringResource(R.string.vision_yes_text), app.wishes.vision) { app.wishes = app.wishes.copy(vision = true) }
}

@Composable
private fun Limits(app: AppModel, next: () -> Unit) = Page(stringResource(R.string.limits_title), stringResource(R.string.limits_text), { Action(stringResource(R.string.next), onClick = next) }) {
    var more by rememberSaveable { mutableStateOf(false) }
    Choice(stringResource(R.string.limits_standard), stringResource(R.string.limits_standard_text), !app.wishes.free) { app.wishes = app.wishes.copy(free = false) }
    Choice(stringResource(R.string.limits_free), stringResource(R.string.limits_free_text), app.wishes.free) { app.wishes = app.wishes.copy(free = true) }
    AnimatedVisibility(app.wishes.free) { T(stringResource(R.string.limits_warning), Modifier.padding(4.dp, 4.dp, 4.dp, 12.dp), Small, Ink) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { more = !more }.padding(4.dp, 12.dp)) {
        T(stringResource(R.string.limits_what), style = type(15.sp, 21.sp, 500), color = Ink)
        AnimatedVisibility(more) { T(stringResource(R.string.limits_explained), Modifier.padding(top = 8.dp), Small, Dim) }
    }
}

@Composable
private fun Priorities(app: AppModel, next: () -> Unit) = Page(stringResource(R.string.priority_title), stringResource(R.string.priority_text), { Action(stringResource(R.string.scan_go), onClick = next) }) {
    for ((p, title, text) in listOf(
        Triple(Priority.SPEED, R.string.priority_speed, R.string.priority_speed_text), Triple(Priority.BALANCE, R.string.priority_balance, R.string.priority_balance_text),
        Triple(Priority.QUALITY, R.string.priority_quality, R.string.priority_quality_text),
    )) Choice(stringResource(title), stringResource(text), app.wishes.priority == p) { app.wishes = app.wishes.copy(priority = p) }
}

@Composable
private fun Scanning(app: AppModel, done: () -> Unit) {
    LaunchedEffect(Unit) { app.scan() }
    val scan = app.scan
    LaunchedEffect(scan.matches) { if (app.scan.matches != null) done() }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Logo(132.dp, busy = true) }
        T(stringResource(R.string.scan_title), style = Title)
        Spacer(Modifier.height(20.dp))
        val d = scan.device
        Fact(stringResource(R.string.scan_phone), Device.name())
        Fact(stringResource(R.string.scan_chip), d?.chip)
        Fact(stringResource(R.string.scan_ram), d?.let { size(it.ram) })
        Fact(stringResource(R.string.scan_disk), d?.let { size(it.disk) })
        Fact(stringResource(R.string.scan_bandwidth), d?.let { "%.0f GB/s".format(it.bandwidth) })
        Fact(stringResource(R.string.scan_models), if (scan.total > 0) "${scan.checked} / ${scan.total}" else null)
        T(scan.checking, Modifier.padding(top = 12.dp, bottom = 36.dp).height(22.dp), Small, Dim, 1)
    }
}

@Composable
private fun Fact(label: String, value: String?) = Row(Modifier.fillMaxWidth().height(38.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    T(label, style = type(16.sp, 22.sp), color = Dim)
    AnimatedVisibility(value != null, enter = fadeIn(tween(300))) { T(value ?: "", style = type(16.sp, 22.sp, 500), lines = 1) }
}

@Composable
private fun Result(app: AppModel, next: () -> Unit) {
    val matches = app.scan.matches ?: return
    if (matches.isEmpty()) return Page(stringResource(R.string.none_title), stringResource(R.string.none_text), { Action(stringResource(R.string.start_over)) { app.scan = app.scan.copy(matches = null) } })
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    val m = matches[chosen.coerceAtMost(matches.lastIndex)]
    Page(stringResource(if (chosen == 0) R.string.result_title else R.string.result_other_title), null, {
        if (app.metered()) T(stringResource(R.string.metered), Modifier.padding(bottom = 6.dp), Small, Ink)
        Action(stringResource(R.string.download_button, size(m.download))) { app.download(m); next() }
    }) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Surface).padding(22.dp)) {
            T(m.model.name, style = type(28.sp, 34.sp, 500))
            T(m.model.maker + ", " + stringResource(if (m.free) R.string.kind_free else R.string.kind_standard), Modifier.padding(top = 2.dp), Small, Dim)
            Spacer(Modifier.height(22.dp))
            T(stringResource(R.string.speed_range, m.range.first, m.range.second), style = Heading)
            T(stringResource(pace(m.speed)), Modifier.padding(top = 2.dp, bottom = 20.dp), Small, Dim)
            for (reason in reasons(app, m)) Row(Modifier.padding(bottom = 10.dp)) {
                Icon(Icons.Check, null, Modifier.padding(top = 2.dp).size(18.dp), tint = White)
                T(reason, Modifier.padding(start = 12.dp), Small)
            }
        }
        if (matches.size > 1) {
            T(stringResource(R.string.result_others), Modifier.padding(top = 28.dp, bottom = 12.dp), type(16.sp, 22.sp, 500))
            matches.take(4).forEachIndexed { i, o ->
                Choice(o.model.name + if (i == 0) " · " + stringResource(R.string.recommended) else "", stringResource(R.string.other_line, o.range.first, o.range.second, size(o.download)), i == chosen) { chosen = i }
            }
        }
        T(stringResource(R.string.estimate_note), Modifier.padding(top = 12.dp), type(13.sp, 19.sp), Dim)
    }
}

/** People read at about five tokens per second. */
private fun pace(speed: Double) = if (speed >= 9) R.string.pace_fast else if (speed >= 5) R.string.pace_even else R.string.pace_slow

@Composable
private fun reasons(app: AppModel, m: Match): List<String> = buildList {
    val w = app.wishes
    val ram = app.scan.device?.ram ?: 0
    add(stringResource(if (m.tight) R.string.reason_tight else R.string.reason_fits, size(m.memory), size(ram)))
    val names = mapOf(Use.CHAT to R.string.good_chat, Use.PROSE to R.string.good_prose, Use.CODE to R.string.good_code, Use.MATH to R.string.good_math, Use.AGENTS to R.string.good_agents)
    val good = w.uses.sortedByDescending { m.model.scores[it.key] ?: 0 }.take(3).map { stringResource(names.getValue(it)) }
    add(stringResource(R.string.reason_good, good.joinToString()))
    val locale = LocalConfiguration.current.locales[0]
    val known = w.languages.filter { m.model.languages.isEmpty() || it in m.model.languages }
    if (known.isNotEmpty()) add(stringResource(R.string.reason_languages, known.joinToString { Locale.forLanguageTag(it).getDisplayLanguage(locale) }))
    if (m.mmproj != null) add(stringResource(R.string.reason_vision))
    if (m.free) add(stringResource(R.string.reason_free))
}

@Composable
private fun Downloading(app: AppModel, back: () -> Unit) {
    val context = LocalContext.current
    val d by DownloadService.state.collectAsState()
    val now = d
    when {
        now != null -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Logo(132.dp, busy = now.phase == Phase.RUNNING || now.phase == Phase.CHECKING) }
            T(stringResource(when (now.phase) { Phase.PAUSED -> R.string.download_paused; Phase.FAILED -> R.string.download_failed; Phase.CHECKING -> R.string.download_checking; else -> R.string.downloading }, now.model.name), style = Title)
            T(when (now.phase) { Phase.FAILED -> now.error ?: ""; Phase.PAUSED -> stringResource(R.string.download_kept); else -> stringResource(R.string.download_leave) }, Modifier.padding(top = 10.dp, bottom = 26.dp), color = Dim)
            Bar(now.fraction)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 26.dp), Arrangement.SpaceBetween) {
                T("${size(now.done)} / ${size(now.total)}", style = Small, color = Dim)
                if (now.speed > 0) T(((now.total - now.done) / now.speed).let { if (it < 60) pluralStringResource(R.plurals.seconds, it.toInt(), it.toInt()) else pluralStringResource(R.plurals.minutes, (it / 60).toInt(), (it / 60).toInt()) }, style = Small, color = Dim)
            }
            if (now.phase == Phase.PAUSED || now.phase == Phase.FAILED) Action(stringResource(R.string.resume)) { DownloadService.resume(context) }
            else Action(stringResource(R.string.pause), now.phase == Phase.RUNNING) { DownloadService.pause(context) }
            Box(Modifier.padding(bottom = 20.dp, top = 6.dp)) { Action(stringResource(R.string.choose_other), strong = false) { DownloadService.discard(context); back() } }
        }
        else -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            val brain = app.brain
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Logo(132.dp, busy = brain !is Brain.Ready && brain !is Brain.Failed) }
            if (brain is Brain.Ready) {
                T(stringResource(R.string.ready_title), style = Title)
                val speed = app.measured ?: app.current?.speed ?: 0f
                T(stringResource(R.string.ready_text, app.current?.name ?: "", "%.1f".format(speed)), Modifier.padding(top = 10.dp, bottom = 32.dp), color = Dim)
            } else if (brain is Brain.Failed) {
                T(stringResource(R.string.load_failed), style = Title)
                T(trouble(brain.reason), Modifier.padding(top = 10.dp, bottom = 32.dp), color = Dim)
                Action(stringResource(R.string.load_anyway), strong = false) { app.wake(reload = true, anyway = true) }
            } else {
                T(stringResource(R.string.testing_title), style = Title)
                T(stringResource(R.string.testing_text), Modifier.padding(top = 10.dp, bottom = 32.dp), color = Dim)
            }
            Action(stringResource(R.string.begin), brain is Brain.Ready || brain is Brain.Failed) { app.screen = Screen.CHAT }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun Bar(fraction: Float) = Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Raised)) {
    val shown by animateFloatAsState(fraction, tween(500), label = "bar")
    Box(Modifier.fillMaxHeight().fillMaxWidth(shown).clip(CircleShape).background(White))
}

@Composable
fun trouble(code: String) = stringResource(when (code) {
    "low" -> R.string.trouble_low
    "crashed" -> R.string.trouble_crashed
    "memory" -> R.string.trouble_memory
    "long" -> R.string.trouble_long
    "image" -> R.string.trouble_image
    else -> R.string.trouble_model
})
