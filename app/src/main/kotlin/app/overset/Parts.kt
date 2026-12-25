package app.overset

import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Lets a text button hang into the margin, so its words line up with the page edge. */
fun Modifier.hang(start: Boolean = false) = offset(x = if (start) (-12).dp else 12.dp)

/** Words you can press. Always at least 48 dp tall. */
@Composable
fun Press(text: String, color: Color, modifier: Modifier = Modifier, style: TextStyle = Type.press, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), Alignment.Center) {
        BasicText(text, style = style.copy(color = color), maxLines = 1)
    }
}

/** The one solid button: ink on the page, like a printed block. */
@Composable
fun Block(text: String, back: Color, ink: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 56.dp).background(back).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp), Alignment.Center) {
        BasicText(text, style = Type.name.copy(color = ink))
    }
}

private val icons = LruCache<String, ImageBitmap>(80)

@Composable
fun AppIcon(app: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var missing by remember(app) { mutableStateOf(false) }
    val icon by produceState(icons[app], app) {
        value = icons[app] ?: withContext(Dispatchers.IO) {
            try {
                context.packageManager.getApplicationIcon(app).toBitmap(96, 96).asImageBitmap().also { icons.put(app, it) }
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
        missing = value == null
    }
    if (missing) return
    Box(modifier.size(24.dp)) { icon?.let { Image(it, null, Modifier.size(24.dp)) } }
}

/** One short message at the bottom, with a way to take the last step back. */
@Stable
class Note {
    var text by mutableStateOf<String?>(null)
        private set
    var action by mutableStateOf<Pair<String, () -> Unit>?>(null)
        private set
    var turn by mutableIntStateOf(0)
        private set

    fun say(message: String, action: Pair<String, () -> Unit>? = null) { text = message; this.action = action; turn++ }
    fun clear() { text = null; action = null }
}

@Composable
fun Notice(note: Note, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val text = note.text ?: return
    LaunchedEffect(note.turn) { delay(7000); note.clear() }
    Row(
        modifier.padding(12.dp).fillMaxWidth().background(if (look.dark) look.paper else look.ink).padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text, Modifier.weight(1f).padding(vertical = 14.dp), Type.body.copy(color = if (look.dark) look.ink else look.paper))
        note.action?.let { (name, act) -> Press(name, if (look.dark) look.pencil else Night.sheetPencil) { act(); note.clear() } }
    }
}

/** A single ruled line to write on. */
@Composable
fun Field(value: String, hint: String, clearLabel: String, focus: FocusRequester, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val look = LocalLook.current
    val style = Type.name
    // Keeps the cursor where it was while typing, and puts it at the end of a word set from outside.
    var typed by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (typed.text != value) typed = TextFieldValue(value, TextRange(value.length))
    Row(
        modifier.fillMaxWidth().drawBehind { drawRect(look.onSheet, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            typed, { typed = it; if (it.text != value) onChange(it.text) }, Modifier.weight(1f).heightIn(min = 56.dp).focusRequester(focus).semantics { contentDescription = hint },
            textStyle = style.copy(color = look.onSheet), singleLine = true, cursorBrush = SolidColor(look.sheetPencil),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) BasicText(hint, style = style.copy(color = look.sheetQuiet), maxLines = 1)
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) Press(clearLabel, look.sheetPencil, Modifier.hang()) { onChange(""); focus.requestFocus() } else Spacer(Modifier.size(1.dp))
    }
}

@Composable
fun rememberFocus() = remember { FocusRequester() }
