package app.overset

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import overset.core.Drawer
import overset.core.Kept

enum class Page(val title: Int) { UPDATES(R.string.updates), TRAY(R.string.tray), SEARCH(R.string.search), KEPT(R.string.kept), SETTINGS(R.string.settings), PICKER(R.string.choose_app) }

private val tabs = listOf(Page.UPDATES, Page.TRAY, Page.SEARCH, Page.KEPT, Page.SETTINGS)

@Composable
fun App(shop: Shop, updatesAsked: Int) {
    val state by shop.state.collectAsStateWithLifecycle()
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var opened by remember { mutableStateOf(shop.opened) }
    var page by rememberSaveable { mutableStateOf(Page.UPDATES) }
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    var drawer by rememberSaveable { mutableStateOf(Drawer.ALL) }
    /** The sentence to bring under the press when a tray opens. */
    var wanted by rememberSaveable { mutableStateOf<String?>(null) }
    /** The page a line was opened from. Back returns there. */
    var from by rememberSaveable { mutableStateOf<Page?>(null) }
    var answered by rememberSaveable { mutableIntStateOf(0) }
    var ticks by remember { mutableStateOf(shop.ticks) }
    val note = remember { Note() }
    val hands = remember { TrayHands() }

    LaunchedEffect(updatesAsked) {
        if (updatesAsked != answered) { answered = updatesAsked; if (updatesAsked > 0) { from = null; page = Page.UPDATES } }
    }

    if (!state.loaded) {
        Box(Modifier.fillMaxSize().background(look.bed))
        return
    }
    if (!opened || state.front.isEmpty()) {
        Opening(state) { shop.opened = true; opened = true }
        return
    }

    fun openTray(of: String?, at: String? = null) { from = page.takeIf { it != Page.TRAY && it != Page.PICKER }; app = of; drawer = Drawer.ALL; wanted = at; page = Page.TRAY }
    fun goTo(to: Page) { from = null; page = to }
    fun isKept(line: TrayLine) = state.kept.any { it.text == line.text && it.app == line.app }
    fun toggleKeep(line: TrayLine) {
        scope.launch {
            shop.setKept { kept ->
                if (kept.any { it.text == line.text && it.app == line.app }) kept.filterNot { it.text == line.text && it.app == line.app }
                else listOf(Kept(line.app, line.label, line.text, System.currentTimeMillis())) + kept
            }
        }
    }
    val failed = stringResource(R.string.share_failed)
    fun share(line: TrayLine) { scope.launch { if (!shareSlip(context, line)) note.say(failed) } }

    /** One step back: out of a drawer, out of one app, then home to the updates. */
    fun back() {
        val origin = from
        when {
            page == Page.PICKER -> page = Page.TRAY
            page != Page.TRAY -> goTo(Page.UPDATES)
            drawer != Drawer.ALL -> drawer = Drawer.ALL
            origin != null -> { app = null; goTo(origin) }
            app != null -> openTray(null)
            else -> goTo(Page.UPDATES)
        }
    }
    BackHandler(page != Page.UPDATES) { back() }

    val focus = remember { FocusRequester() }
    LaunchedEffect(page) {
        // A way back belongs to the page it happened on.
        note.clear()
        if (page != Page.SEARCH && page != Page.PICKER) focus.requestFocus()
    }

    Column(
        Modifier.fillMaxSize().background(if (page == Page.TRAY) look.bed else look.sheet).focusRequester(focus)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val digit = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five).indexOf(e.key)
                when {
                    e.isCtrlPressed && digit >= 0 -> goTo(tabs[digit])
                    e.isCtrlPressed && e.key == Key.F || e.key == Key.Slash -> goTo(Page.SEARCH)
                    e.isCtrlPressed && e.key == Key.O -> page = Page.PICKER
                    e.key == Key.Escape && page != Page.UPDATES -> back()
                    page == Page.TRAY && !e.isCtrlPressed -> return@onKeyEvent hands.press(e.key)
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusable()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        // The names sit on top of the keyboard, unless that would leave no room to read.
        val density = LocalDensity.current
        val typing = WindowInsets.ime.getBottom(density) > 0
        val short = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } < 520.dp
        val named = page != Page.PICKER && !(typing && short)
        // Keeps your place in the tray, your search and your scrolling while you visit another page.
        val pages = rememberSaveableStateHolder()
        Box(Modifier.weight(1f).fillMaxWidth().then(if (named) Modifier else Modifier.imePadding())) {
            val still = LocalStill.current
            AnimatedContent(
                page, Modifier.fillMaxSize(),
                transitionSpec = {
                    if (still) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn(tween(120, 40)) togetherWith fadeOut(tween(60))
                },
                label = "page",
            ) { at -> pages.SaveableStateProvider(at) {
                when (at) {
                    Page.TRAY -> TrayPage(
                        shop, state, app, drawer, wanted, ticks, hands,
                        onDrawer = { drawer = it }, onPick = { page = Page.PICKER }, onApp = { of, text -> openTray(of, text) },
                        onSettled = { wanted = null }, isKept = ::isKept, onKeep = ::toggleKeep, onShare = ::share,
                    )
                    Page.UPDATES -> {
                        // This is the first page, so leaving the app counts as leaving the page.
                        LifecycleStartEffect(Unit) { onStopOrDispose { shop.markSeen() } }
                        UpdatesPage(state, shop.tellMe, onLook = { scope.launch { shop.read() } }, onTell = { goTo(Page.SETTINGS) }, onLine = { of, text -> openTray(of, text) })
                    }
                    Page.SEARCH -> SearchPage(shop, state, onLine = { openTray(it.app, it.text) })
                    Page.KEPT -> KeptPage(state, note, onShare = ::share, onLine = { openTray(it.app, it.text) }) { change -> scope.launch { shop.setKept(change) } }
                    Page.SETTINGS -> SettingsPage(shop, ticks) { ticks = it; shop.ticks = it }
                    Page.PICKER -> PickerPage(state, app, onClose = { page = Page.TRAY }) { openTray(it) }
                }
            } }
            Notice(note, Modifier.align(Alignment.BottomCenter))
        }
        if (named) Tabs(page, state.unseen) { goTo(it) }
    }
}

@Composable
private fun Tabs(page: Page, unseen: Int, onPage: (Page) -> Unit) {
    val look = LocalLook.current
    val back = if (page == Page.TRAY) look.bed else look.sheet
    val on = if (look.dark) look.onSheet else look.ink
    val measurer = rememberTextMeasurer()
    val names = tabs.map { stringResource(it.title) }
    val style = Type.label.copy(fontWeight = Type.press.fontWeight, textAlign = TextAlign.Center)
    BoxWithConstraints(Modifier.fillMaxWidth().background(back)) {
        // All five names share one size: the largest at which the longest still fits.
        val room = constraints.maxWidth / tabs.size - with(LocalDensity.current) { 12.dp.roundToPx() }
        val fitting = remember(names, room, LocalDensity.current) {
            generateSequence(14f) { it - 0.5f }.takeWhile { it > 8f }
                .firstOrNull { s -> names.all { measurer.measure(it, style.copy(fontSize = s.sp)).size.width <= room } } ?: 8f
        }
        Row(
            Modifier.fillMaxWidth()
                .drawBehind { drawRect(look.rule, size = Size(size.width, 1.dp.toPx())) }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 8.dp),
        ) {
            for (tab in tabs) {
                val selected = tab == page
                val name = stringResource(tab.title)
                val count = if (tab == Page.UPDATES && unseen > 0) unseen else 0
                val spoken = if (count > 0) name + ", " + pluralStringResource(R.plurals.tally_new, count, number(count)) else name
                Box(
                    Modifier.weight(1f).heightIn(min = 56.dp)
                        .selectable(selected, role = Role.Tab) { onPage(tab) }
                        .semantics { contentDescription = spoken }
                        .drawBehind {
                            if (selected) drawRect(on, Offset(size.width / 2 - 14.dp.toPx(), 0f), Size(28.dp.toPx(), 3.dp.toPx()))
                            if (count > 0) drawCircle(look.bedPencil, 3.5.dp.toPx(), Offset(size.width / 2, size.height - 9.dp.toPx()))
                        },
                    Alignment.Center,
                ) {
                    BasicText(
                        name, style = style.copy(color = if (selected) on else if (page == Page.TRAY) look.quiet else look.sheetQuiet, fontSize = fitting.sp),
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}
