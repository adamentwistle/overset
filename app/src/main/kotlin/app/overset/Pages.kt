package app.overset

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import overset.core.Change
import overset.core.Kept
import overset.core.Line
import overset.core.Mark
import overset.core.Proof
import overset.core.Sense
import overset.core.markUp

@Composable
fun Pile(latest: List<String>, modifier: Modifier) {
    val look = LocalLook.current
    val context = LocalContext.current
    val density = LocalDensity.current
    Canvas(modifier.clipToBounds().background(look.bed)) {
        val slug = SLUG.toPx()
        val metal = Metal(context, density, look, slug, size.width.toInt())
        metal.light(0f)
        drawIntoCanvas { c -> for (i in 0..(size.height / slug).toInt()) metal.draw(c.nativeCanvas, size.height - (i + 1) * slug, latest.getOrNull(latest.lastIndex - i), false) }
    }
}

@Composable
fun OpeningFoot(state: ShopState, reading: Reading?, ready: Boolean, onOpen: () -> Unit) {
    val look = LocalLook.current
    Column(
        Modifier.fillMaxWidth().background(look.paper).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        val count = reading?.lines ?: state.total
        val apps = reading?.apps ?: state.apps.count { it.lines > 0 }
        BasicText(
            pluralStringResource(R.plurals.lines, count, number(count)) + if (apps > 0) " " + pluralStringResource(R.plurals.in_apps, apps, number(apps)) else "",
            style = Type.head.copy(color = look.ink),
        )
        Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), Alignment.CenterStart) {
            if (ready) Block(stringResource(R.string.start), look.ink, look.paper, Modifier.fillMaxWidth()) { onOpen() }
            else if (state.problem) BasicText(stringResource(R.string.save_problem), style = Type.body.copy(color = look.ink))
            else BasicText(
                if (reading == null) stringResource(R.string.opening_start)
                else if (reading.done == reading.of) stringResource(R.string.opening_sorting)
                else if (reading.named) stringResource(R.string.opening_reading, reading.label)
                else stringResource(R.string.opening_reading_part),
                style = Type.body.copy(color = look.inkQuiet), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val pagePadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    BasicText(text, modifier.padding(top = 20.dp, bottom = 12.dp).semantics { heading() }, Type.mast.copy(color = LocalLook.current.onSheet))

/** Written out here, because Android would say it in the phone's language in the middle of an English label. */
@Composable
private fun ago(at: Long): String {
    val minutes = ((System.currentTimeMillis() - at) / 60_000).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.just_now)
        minutes < 60 -> pluralStringResource(R.plurals.minutes_ago, minutes, minutes)
        minutes < 60 * 24 -> pluralStringResource(R.plurals.hours_ago, minutes / 60, minutes / 60)
        else -> pluralStringResource(R.plurals.days_ago, minutes / 1440, minutes / 1440)
    }
}

@Composable
fun UpdatesPage(state: ShopState, told: Boolean, onLook: () -> Unit, onTell: () -> Unit, onLine: (String, String) -> Unit) {
    val look = LocalLook.current
    val whole = rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf<String>() }
    val example = rememberExample()
    Column(Modifier.fillMaxSize().background(look.sheet).statusBarsPadding()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = pagePadding) {
            if (state.proofs.isEmpty()) {
                item("waiting") { Waiting(state, told, onTell) }
                item("example") { Example { ExampleLines(example) } }
            } else {
                item("title") {
                    Title(stringResource(R.string.updates))
                    BasicText(stringResource(R.string.updates_body), Modifier.widthIn(max = 480.dp).padding(bottom = 12.dp), Type.body.copy(color = look.sheetQuiet))
                }
                for (proof in state.proofs) {
                    val id = "${proof.app}-${proof.at}"
                    val r = proof.revision
                    item(id) { ProofHead(proof, proof.at > state.seenAt) }
                    part(id, REWORDED, r.changed, whole) { Reworded(it) { onLine(proof.app, it.after) } }
                    part(id, CUT, r.removed, whole) { Cut(it) }
                    part(id, NEW, r.added, whole) { New(it) { onLine(proof.app, it.text) } }
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Arrangement.Center) {
            val busy = state.reading != null
            BasicText(
                if (state.problem) stringResource(R.string.save_problem) else stringResource(R.string.last_looked, ago(state.checkedAt)),
                Modifier.align(Alignment.CenterVertically).padding(horizontal = 12.dp, vertical = 8.dp), Type.label.copy(color = look.sheetQuiet),
            )
            Press(stringResource(if (busy) R.string.looking else R.string.look_now), if (busy) look.sheetQuiet else look.sheetPencil) { if (!busy) onLook() }
        }
    }
}

/** What the page is for, on the days when there is nothing to report. */
@Composable
private fun Waiting(state: ShopState, told: Boolean, onTell: () -> Unit) {
    val look = LocalLook.current
    val apps = state.apps.count { it.lines > 0 }
    // On a small screen the example has to peek in, or nobody would know it is there.
    val short = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 640.dp * LocalDensity.current.fontScale
    val style = if (short) Type.head else Type.mast
    Column(Modifier.padding(bottom = if (told) 20.dp else 8.dp)) {
        BasicText(pluralStringResource(R.plurals.watching, apps, number(apps)), Modifier.padding(top = 20.dp, bottom = 12.dp).semantics { heading() }, style.copy(color = look.onSheet))
        BasicText(stringResource(R.string.watching_body), Modifier.widthIn(max = 480.dp), Type.body.copy(color = look.onSheet))
        if (!told) Press(stringResource(R.string.tell_me), look.sheetPencil, Modifier.hang(start = true), onClick = onTell)
    }
}

/** A frame with its label set into the top edge, so nobody takes what is inside for news. */
@Composable
private fun Example(content: @Composable () -> Unit) {
    val look = LocalLook.current
    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().drawBehind {
        val line = 2.dp.toPx()
        drawRect(look.onSheet, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), style = Stroke(line))
    }) {
        BasicText(stringResource(R.string.example), Modifier.background(look.onSheet).padding(horizontal = 16.dp, vertical = 6.dp).semantics { heading() }, Type.name.copy(color = look.sheet))
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            BasicText(stringResource(R.string.example_body), Modifier.padding(top = 12.dp).widthIn(max = 480.dp), Type.label.copy(color = look.sheetQuiet))
            content()
        }
    }
}

@Composable
private fun ExampleLines(proof: Proof) {
    val look = LocalLook.current
    val r = proof.revision
    BasicText(proof.label, Modifier.padding(top = 14.dp), Type.head.copy(color = look.onSheet))
    BasicText(stringResource(R.string.example_from_to, proof.from, proof.to), Modifier.padding(top = 4.dp), Type.label.copy(color = look.sheetQuiet))
    PartHead(REWORDED)
    r.changed.forEach { Reworded(it, null) }
    PartHead(CUT)
    r.removed.forEach { Cut(it) }
    PartHead(NEW)
    r.added.forEach { New(it, null) }
}

/** One of the three things an update can do to a sentence. */
private data class Part(val name: Int, val body: Int)

private val REWORDED = Part(R.string.part_reworded, R.string.part_reworded_body)
private val CUT = Part(R.string.part_cut, R.string.part_cut_body)
private val NEW = Part(R.string.part_new, R.string.part_new_body)

private fun <T> LazyListScope.part(id: String, part: Part, lines: List<T>, whole: MutableList<String>, line: @Composable (T) -> Unit) {
    if (lines.isEmpty()) return
    val key = "$id ${part.name}"
    val limit = if (key in whole) lines.size else FEW
    item(key) { PartHead(part) }
    items(minOf(limit, lines.size), { "$key $it" }) { line(lines[it]) }
    if (lines.size > limit) item("$key all") {
        Press(stringResource(R.string.show_all, number(lines.size)), LocalLook.current.sheetPencil, Modifier.padding(start = 8.dp)) { whole += key }
    }
}

@Composable
private fun PartHead(part: Part) {
    val look = LocalLook.current
    Column(Modifier.padding(top = 18.dp, bottom = 4.dp).widthIn(max = 480.dp)) {
        BasicText(stringResource(part.name), Modifier.semantics { heading() }, Type.press.copy(color = look.onSheet))
        BasicText(stringResource(part.body), style = Type.label.copy(color = look.sheetQuiet))
    }
}

@Composable
private fun New(line: Line, onClick: (() -> Unit)?) =
    Mark(AnnotatedString(line.text.shown()), noteOn(line.text), stringResource(R.string.spoken_new, line.text.spoken(stringResource(R.string.blank))), added = true, onClick)

@Composable
private fun Cut(line: Line) = Mark(
    AnnotatedString(line.text.shown(), cut(LocalLook.current)), noteOn(line.text),
    stringResource(R.string.spoken_cut, line.text.spoken(stringResource(R.string.blank))), onClick = null,
)

@Composable
private fun Reworded(change: Change, onClick: (() -> Unit)?) {
    val blank = stringResource(R.string.blank)
    Mark(marked(change.before, change.after), noteOn(change), stringResource(R.string.spoken_changed, change.before.spoken(blank), change.after.spoken(blank)), onClick = onClick)
}

/** Lines of each part shown before asking for the rest. */
private const val FEW = 5

private fun cut(look: Look) = SpanStyle(look.sheetQuiet, textDecoration = TextDecoration.LineThrough)

@Composable
private fun marked(before: String, after: String): AnnotatedString {
    val look = LocalLook.current
    return remember(before, after, look) {
        buildAnnotatedString {
            markUp(before.shown(), after.shown()).forEachIndexed { i, piece ->
                if (i > 0) append(' ')
                when (piece.mark) {
                    Mark.KEPT -> append(piece.text)
                    Mark.CUT -> withStyle(cut(look)) { append(piece.text) }
                    Mark.SET -> withStyle(SpanStyle(look.sheetPencil)) { append(piece.text) }
                }
            }
        }
    }
}

@Composable
private fun ProofHead(proof: Proof, unseen: Boolean) {
    val look = LocalLook.current
    val r = proof.revision
    val tally = buildList {
        if (r.added.isNotEmpty()) add(pluralStringResource(R.plurals.tally_new, r.added.size, number(r.added.size)))
        if (r.changed.isNotEmpty()) add(pluralStringResource(R.plurals.tally_reworded, r.changed.size, number(r.changed.size)))
        if (r.removed.isNotEmpty()) add(pluralStringResource(R.plurals.tally_cut, r.removed.size, number(r.removed.size)))
    }.joinToString(", ")
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp).drawBehind { drawRect(look.onSheet, size = Size(size.width, 2.dp.toPx())) }.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(proof.app, Modifier.padding(end = 10.dp))
            BasicText(proof.label, Modifier.weight(1f).semantics { heading() }, Type.head.copy(color = look.onSheet), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (unseen) Box(Modifier.size(9.dp).drawBehind { drawCircle(look.sheetPencil) })
        }
        BasicText(stringResource(R.string.from_to, proof.from, proof.to, ago(proof.at)), Modifier.padding(top = 4.dp), Type.label.copy(color = look.sheetQuiet))
        BasicText(tally, style = Type.label.copy(color = look.onSheet))
        val weight = remember(r) { weigh(r) }.map { (sense, n) ->
            pluralStringResource(when (sense) { Sense.MONEY -> R.plurals.weighs_money; Sense.PRIVACY -> R.plurals.weighs_privacy; else -> R.plurals.weighs_choice }, n, number(n))
        }
        if (weight.isNotEmpty()) BasicText(stringResource(R.string.weighs, weight.joinToString(", ")), Modifier.padding(top = 2.dp), Type.label.copy(color = look.onSheet, fontWeight = Type.press.fontWeight))
    }
}

/** One corrected line with a note in plain words. A new line carries the blue change bar that proofs have in the margin. */
@Composable
private fun Mark(text: AnnotatedString, note: String?, spoken: String, added: Boolean = false, onClick: (() -> Unit)?) {
    val look = LocalLook.current
    Column(
        Modifier.fillMaxWidth().widthIn(max = 680.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = if (note == null) spoken else "$spoken\n$note" }
            .drawBehind {
                if (added) drawRect(look.sheetPencil, Offset(0f, 13.dp.toPx()), Size(4.dp.toPx(), size.height - 24.dp.toPx()))
            }.padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        BasicText(text, style = Type.read.copy(color = look.onSheet))
        if (note != null) BasicText(note, Modifier.padding(top = 2.dp), Type.label.copy(color = look.sheetQuiet))
    }
}

@Composable
fun SearchPage(shop: Shop, state: ShopState, onLine: (TrayLine) -> Unit) {
    val look = LocalLook.current
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf(Shop.Found(emptyList(), 0, false)) }
    val focus = rememberFocus()
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    LaunchedEffect(query, state.apps) {
        if (query.isBlank()) { found = Shop.Found(emptyList(), 0, false); return@LaunchedEffect }
        delay(180)
        found = Shop.Found(emptyList(), 0, false)
        shop.search(query).collect { found = it }
    }
    Column(Modifier.fillMaxSize().background(look.sheet).statusBarsPadding()) {
        Field(query, stringResource(R.string.search_hint), stringResource(R.string.clear), focus, Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)) { query = it.take(80) }
        when {
            query.isBlank() -> Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                BasicText(stringResource(R.string.search_idle), Modifier.padding(bottom = 8.dp), Type.body.copy(color = look.sheetQuiet))
                for (word in stringResource(R.string.search_try).lines()) {
                    BasicText(word, Modifier.fillMaxWidth().clickable(role = Role.Button) { query = word }.heightIn(min = 56.dp).padding(vertical = 4.dp), Type.mast.copy(color = look.onSheet))
                }
            }
            found.finished && found.total == 0 -> Blank(stringResource(R.string.search_none), "“$query”", null) {}
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding) {
                item {
                    val count = pluralStringResource(R.plurals.lines, found.total, number(found.total))
                    val more = if (found.total > found.lines.size) ". " + stringResource(R.string.search_most, number(found.lines.size)) else ""
                    if (found.total > 0) BasicText(count + more, Modifier.padding(vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, Type.label.copy(color = look.sheetQuiet))
                }
                items(found.lines, { it.text }) { line -> Row(line, highlight(line.text.shown(), query)) { onLine(line) } }
            }
        }
    }
}

@Composable
private fun highlight(text: String, query: String): AnnotatedString {
    val look = LocalLook.current
    return remember(text, query, look) {
        buildAnnotatedString {
            append(text)
            for (word in query.trim().split(Regex("\\s+"))) {
                var at = if (word.isEmpty()) -1 else text.indexOf(word, ignoreCase = true)
                while (at >= 0) {
                    addStyle(SpanStyle(look.sheetPencil), at, minOf(at + word.length, text.length))
                    at = text.indexOf(word, at + word.length, ignoreCase = true)
                }
            }
        }
    }
}

@Composable
private fun Row(line: TrayLine, text: AnnotatedString, onClick: () -> Unit) {
    val look = LocalLook.current
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).drawBehind { drawRect(look.rule, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }.padding(vertical = 14.dp),
    ) {
        BasicText(text, Modifier.widthIn(max = 680.dp), Type.read.copy(color = look.onSheet))
        BasicText(line.label, Modifier.padding(top = 4.dp), Type.label.copy(color = look.sheetQuiet))
    }
}

@Composable
fun KeptPage(state: ShopState, note: Note, onShare: (TrayLine) -> Unit, onLine: (TrayLine) -> Unit, onChange: ((List<Kept>) -> List<Kept>) -> Unit) {
    val look = LocalLook.current
    Column(Modifier.fillMaxSize().background(look.sheet).statusBarsPadding()) {
        if (state.kept.isEmpty()) { Blank(stringResource(R.string.kept_none), stringResource(R.string.kept_none_body), null) {}; return@Column }
        val removed = stringResource(R.string.removed)
        val undo = stringResource(R.string.undo)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding) {
            item { Title(stringResource(R.string.kept)) }
            items(state.kept, { "${it.app} ${it.text}" }) { kept ->
                val line = TrayLine(kept.app, kept.label, kept.text)
                val here = state.apps.any { it.app == kept.app }
                Column(Modifier.animateItem().fillMaxWidth().drawBehind { drawRect(look.rule, size = Size(size.width, 1.dp.toPx())) }.padding(top = 16.dp, bottom = 4.dp)) {
                    BasicText(kept.text.shown(), Modifier.widthIn(max = 680.dp).fillMaxWidth().then(if (here) Modifier.clickable { onLine(line) } else Modifier), Type.head.copy(color = look.onSheet))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(kept.label, Modifier.weight(1f), Type.label.copy(color = look.sheetQuiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Press(stringResource(R.string.share), look.sheetPencil, Modifier.hang()) { onShare(line) }
                        Press(stringResource(R.string.remove), look.sheetPencil, Modifier.hang()) {
                            val at = state.kept.indexOf(kept)
                            onChange { it - kept }
                            note.say(removed, undo to { onChange { list -> if (kept in list) list else list.toMutableList().apply { add(at.coerceIn(0, size), kept) } } })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PickerPage(state: ShopState, current: String?, onClose: () -> Unit, onPick: (String?) -> Unit) {
    val look = LocalLook.current
    var filter by rememberSaveable { mutableStateOf("") }
    val focus = rememberFocus()
    val apps = remember(state.apps, filter) {
        state.apps.filter { it.lines > 0 && it.label.contains(filter.trim(), ignoreCase = true) }.sortedByDescending { it.lines }
    }
    Column(Modifier.fillMaxSize().background(look.sheet).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(filter, stringResource(R.string.picker_filter), stringResource(R.string.clear), focus, Modifier.weight(1f)) { filter = it.take(80) }
            Press(stringResource(R.string.close), look.sheetPencil, onClick = onClose)
        }
        if (apps.isEmpty()) { Blank(stringResource(R.string.picker_none), "“$filter”", null) {}; return@Column }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        ) {
            if (filter.isBlank()) item { Choice(null, stringResource(R.string.all_apps), state.total, current == null) { onPick(null) } }
            items(apps, { it.app }) { a -> Choice(a.app, a.label, a.lines, current == a.app) { onPick(a.app) } }
            if (state.unreadable.isNotEmpty()) item {
                BasicText(
                    pluralStringResource(R.plurals.unreadable, state.unreadable.size, state.unreadable.size, state.unreadable.joinToString(", ")),
                    Modifier.padding(20.dp), Type.label.copy(color = look.sheetQuiet),
                )
            }
        }
    }
}

@Composable
private fun Choice(app: String?, label: String, lines: Int, on: Boolean, onClick: () -> Unit) {
    val look = LocalLook.current
    Row(
        Modifier.fillMaxWidth().then(if (on) Modifier.background(look.onSheet) else Modifier).clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (app != null) AppIcon(app, Modifier.padding(end = 14.dp))
        BasicText(label, Modifier.weight(1f), Type.name.copy(color = if (on) look.sheet else look.onSheet), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(number(lines), Modifier.padding(start = 12.dp), Type.label.copy(color = if (on) look.sheet else look.sheetQuiet))
    }
}

@Composable
fun SettingsPage(shop: Shop, ticks: Boolean, onTicks: (Boolean) -> Unit) {
    val look = LocalLook.current
    val context = LocalContext.current
    var tell by remember { mutableStateOf(shop.tellMe) }
    var allowed by remember { mutableStateOf(true) }
    var asking by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asking = false; allowed = it }
    Column(Modifier.fillMaxSize().background(look.sheet).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
        Title(stringResource(R.string.settings))
        Switch(stringResource(R.string.set_tell), stringResource(R.string.set_tell_body), tell) {
            tell = it
            shop.tellMe = it
            if (it && !allowed && Build.VERSION.SDK_INT >= 33) {
                asking = true
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (tell && !allowed && !asking) {
            BasicText(stringResource(R.string.set_tell_refused), Modifier.widthIn(max = 480.dp).padding(top = 4.dp), Type.body.copy(color = look.onSheet))
            Press(stringResource(R.string.set_allow), look.sheetPencil, Modifier.hang(start = true)) {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
        }
        Switch(stringResource(R.string.set_ticks), stringResource(R.string.set_ticks_body), ticks, onTicks)
        About(R.string.about_private, R.string.about_private_body)
        About(R.string.about_honest, R.string.about_honest_body)
        About(R.string.about_name, R.string.about_name_body)
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        BasicText(stringResource(R.string.version, version), Modifier.padding(top = 28.dp), Type.label.copy(color = look.sheetQuiet))
    }
}

@Composable
private fun About(title: Int, body: Int) {
    val look = LocalLook.current
    BasicText(stringResource(title), Modifier.padding(top = 34.dp).semantics { heading() }, Type.name.copy(color = look.onSheet))
    BasicText(stringResource(body), Modifier.padding(top = 6.dp).widthIn(max = 480.dp), Type.body.copy(color = look.sheetQuiet))
}

/** A switch drawn as a sort in its case: empty box or solid ink. */
@Composable
private fun Switch(title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val look = LocalLook.current
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange)
            .drawBehind { drawRect(look.rule, size = Size(size.width, 1.dp.toPx())) }.padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 20.dp)) {
            BasicText(title, style = Type.press.copy(color = look.onSheet))
            BasicText(body, Modifier.padding(top = 2.dp), Type.label.copy(color = look.sheetQuiet))
        }
        Box(Modifier.size(28.dp).drawBehind {
            val line = 2.dp.toPx()
            drawRect(look.onSheet, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), style = Stroke(line))
            if (on) drawRect(look.onSheet, Offset(size.width * 0.24f, size.height * 0.24f), Size(size.width * 0.52f, size.height * 0.52f))
        })
    }
}
