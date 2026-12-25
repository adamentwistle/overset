package app.overset

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import overset.core.Drawer

/** Keyboard commands for whichever tray is on screen. */
class TrayHands {
    var act: ((Key) -> Boolean)? = null
    fun press(key: Key) = act?.invoke(key) ?: false
}

private val drawerNames = mapOf(
    Drawer.ALL to R.string.drawer_all, Drawer.TROUBLE to R.string.drawer_trouble, Drawer.FINAL to R.string.drawer_final,
    Drawer.SORRY to R.string.drawer_sorry, Drawer.STAFF to R.string.drawer_staff,
)

@Composable
fun TrayPage(
    shop: Shop, state: ShopState, app: String?, drawer: Drawer, wanted: String?, ticks: Boolean, hands: TrayHands,
    onDrawer: (Drawer) -> Unit, onPick: () -> Unit, onApp: (String?, String?) -> Unit, onSettled: () -> Unit,
    isKept: (TrayLine) -> Boolean, onKeep: (TrayLine) -> Unit, onShare: (TrayLine) -> Unit,
) {
    val look = LocalLook.current
    val entry = state.apps.firstOrNull { it.app == app }
    val whole by produceState(if (app == null) state.front else null, app, entry?.build, state.front) {
        value = if (app == null) state.front else shop.tray(app)
    }
    val lines = remember(whole, drawer) { whole?.filter { drawer.holds(it.text) } }
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val short = height < 480.dp

    Column(Modifier.fillMaxSize().background(look.bed).statusBarsPadding()) {
        val title = if (app == null) stringResource(R.string.all_apps) else entry?.label ?: app
        // Across all apps the tray holds a selection, and the heading says so.
        val tally = when {
            lines == null -> ""
            app == null && drawer == Drawer.ALL && lines.size < state.total -> stringResource(R.string.best_of, number(lines.size), number(state.total))
            else -> pluralStringResource(R.plurals.lines, lines.size, number(lines.size))
        }
        val pick = stringResource(R.string.choose_app)
        val heading: @Composable (Modifier) -> Unit = { m ->
            Row(
                m.heightIn(min = 52.dp).clickable(onClickLabel = pick, role = Role.DropdownList, onClick = onPick).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(title, Modifier.weight(1f, fill = false).semantics { heading() }, Type.name.copy(color = look.onBed), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.padding(start = 10.dp, top = 4.dp).width(12.dp).height(8.dp).drawBehind {
                        drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height); close() }, look.onBed)
                    })
                }
                BasicText(tally, style = Type.label.copy(color = look.quiet), maxLines = 1)
            }
        }
        if (short) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { heading(Modifier.weight(1f)); Drawers(drawer, onDrawer, Modifier.weight(1.4f)) }
        else { heading(Modifier.fillMaxWidth().padding(top = 4.dp))
            if (app == null && height >= 640.dp * LocalDensity.current.fontScale) BasicText(stringResource(R.string.tray_body), Modifier.padding(horizontal = 20.dp), Type.label.copy(color = look.quiet))
            Drawers(drawer, onDrawer, Modifier.fillMaxWidth()) }

        when {
            lines == null -> Box(Modifier.fillMaxSize())
            lines.isEmpty() -> Blank(
                stringResource(if (whole.isNullOrEmpty()) R.string.app_gone else R.string.drawer_empty),
                stringResource(if (whole.isNullOrEmpty()) R.string.app_gone_body else R.string.drawer_empty_body),
                if (whole.isNullOrEmpty()) stringResource(R.string.back_to_all) else stringResource(R.string.drawer_all),
            ) { if (whole.isNullOrEmpty()) onApp(null, null) else onDrawer(Drawer.ALL) }
            else -> Lines(lines, app, drawer, wanted, ticks, hands, onApp, onSettled, isKept, onKeep, onShare)
        }
    }
}

@Composable
private fun Lines(
    lines: List<TrayLine>, app: String?, drawer: Drawer, wanted: String?, ticks: Boolean, hands: TrayHands,
    onApp: (String?, String?) -> Unit, onSettled: () -> Unit, isKept: (TrayLine) -> Boolean, onKeep: (TrayLine) -> Unit, onShare: (TrayLine) -> Unit,
) {
    val look = LocalLook.current
    val still = LocalStill.current
    val scope = rememberCoroutineScope()
    var place by rememberSaveable(app, drawer) { mutableIntStateOf(-1) }
    // The words too, because a new reading can move the line to another place in the tray.
    var held by rememberSaveable(app, drawer) { mutableStateOf<String?>(null) }
    val tray = remember(lines) {
        val at = (wanted ?: held)?.let { w -> lines.indexOfFirst { it.text == w } } ?: -1
        TrayState(lines.size, if (at >= 0) at else place.coerceIn(lines.indices), rollIn = at < 0 && place < 0)
    }
    LaunchedEffect(tray) { onSettled(); snapshotFlow { if (tray.arriving) null else tray.line }.collect { if (it != null) { place = it; held = lines[it].text } } }
    DisposableEffect(tray) {
        val act = { key: Key ->
            val to = when (key) {
                Key.DirectionDown, Key.J -> tray.line + 1
                Key.DirectionUp, Key.K -> tray.line - 1
                Key.PageDown, Key.Spacebar -> tray.line + 10
                Key.PageUp -> tray.line - 10
                Key.MoveHome -> 0
                Key.MoveEnd -> lines.size
                else -> null
            }
            when {
                to != null -> { scope.launch { tray.goTo(to, still) }; true }
                key == Key.B -> { onKeep(lines[tray.line]); true }
                key == Key.S -> { onShare(lines[tray.line]); true }
                key == Key.Enter && app == null -> { lines[tray.line].let { onApp(it.app, it.text) }; true }
                else -> false
            }
        }
        hands.act = act
        onDispose { if (hands.act === act) hands.act = null }
    }
    Tray(lines, tray, ticks, Modifier.fillMaxSize()) { line ->
        val open = stringResource(R.string.open_app_tray, line.label)
        Column(Modifier.fillMaxSize(), Arrangement.Bottom) {
            noteOn(line.text)?.let { BasicText(it, Modifier.weight(1f).padding(start = 20.dp, end = 20.dp, top = 4.dp), Type.label.copy(color = look.inkQuiet), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .then(if (app == null) Modifier.clickable(onClickLabel = open, role = Role.Button) { onApp(line.app, line.text) } else Modifier)
                        .padding(start = 12.dp, end = 8.dp),
                    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                ) {
                    AppIcon(line.app)
                    BasicText(line.label, style = Type.label.copy(color = look.inkQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val kept = isKept(line)
                Press(stringResource(if (kept) R.string.kept_done else R.string.keep), if (kept) look.ink else look.pencil) { onKeep(line) }
                Press(stringResource(R.string.share), look.pencil) { onShare(line) }
            }
        }
    }
}

@Composable
private fun Drawers(drawer: Drawer, onDrawer: (Drawer) -> Unit, modifier: Modifier) {
    val look = LocalLook.current
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        for (d in Drawer.entries) {
            val on = d == drawer
            val bar by animateFloatAsState(if (on) 1f else 0f, tween(if (LocalStill.current) 0 else 140), label = "bar")
            Box(
                Modifier.heightIn(min = 48.dp).selectable(on, role = Role.Tab) { onDrawer(d) }.padding(horizontal = 12.dp)
                    .drawBehind { drawRect(look.onBed, Offset(0f, size.height - 6.dp.toPx()), Size(size.width * bar, 2.dp.toPx())) },
                Alignment.Center,
            ) { BasicText(stringResource(drawerNames.getValue(d)), style = Type.press.copy(color = if (on) look.onBed else look.quiet), maxLines = 1) }
        }
    }
}

/** An empty page still says something in the voice of the shop. */
@Composable
fun Blank(title: String, body: String, action: String?, onAction: () -> Unit) {
    val look = LocalLook.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp)) {
        BasicText(title, Modifier.semantics { heading() }, Type.mast.copy(color = look.onSheet))
        BasicText(body, Modifier.padding(top = 18.dp).widthIn(max = 440.dp), Type.body.copy(color = if (look.dark) look.sheetQuiet else look.quiet))
        if (action != null) Block(action, look.onSheet, look.sheet, Modifier.padding(top = 28.dp)) { onAction() }
    }
}

/** First launch. The metal piles up behind the page while the apps are really being read. */
@Composable
fun Opening(state: ShopState, onOpen: () -> Unit) {
    val look = LocalLook.current
    val reading = state.reading
    val ready = state.front.isNotEmpty() && reading == null
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.let { it.width.toDp() to it.height.toDp() } }
    // Large text needs the room the pile would take.
    val short = window.second < 640.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            val style = if (short) Type.mast.copy(fontSize = 46.sp, lineHeight = 43.sp) else Type.mast
            BasicText(stringResource(R.string.opening_line), Modifier.padding(top = if (short) 20.dp else 36.dp).widthIn(max = 640.dp).semantics { heading() }, style.copy(color = look.onSheet))
            BasicText(stringResource(R.string.opening_body), Modifier.padding(top = 18.dp, bottom = 24.dp).widthIn(max = 480.dp), Type.body.copy(color = look.sheetQuiet))
        }
    }
    if (window.first > window.second && window.first >= 600.dp) {
        Row(Modifier.fillMaxSize().background(look.sheet)) {
            words(Modifier.weight(1f).fillMaxHeight().safeDrawingPadding())
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Pile(state.latest, Modifier.fillMaxWidth().weight(1f))
                OpeningFoot(state, reading, ready, onOpen)
            }
        }
    } else Column(Modifier.fillMaxSize().background(look.sheet).statusBarsPadding()) {
        words(Modifier.weight(1f))
        if (!short) Pile(state.latest, Modifier.fillMaxWidth().height(SLUG * 5))
        OpeningFoot(state, reading, ready, onOpen)
    }
}
