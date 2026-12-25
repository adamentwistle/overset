package app.overset

import android.provider.Settings
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import overset.core.BLANK

/** Lead, ink, paper and one blue pencil. */
@Immutable
data class Look(
    val dark: Boolean,
    /** The bed the type lies in, and what is written on it. */
    val bed: Color, val onBed: Color, val quiet: Color, val bedPencil: Color,
    /** The four stops of a slug from its lit upper edge to its shaded lower one. */
    val slug: List<Color>, val face: Color, val faceShade: Color, val faceLight: Color, val shine: Color,
    val paper: Color, val ink: Color, val inkQuiet: Color, val pencil: Color,
    /** The proof sheet used for reading pages. */
    val sheet: Color, val onSheet: Color, val sheetQuiet: Color, val sheetPencil: Color, val rule: Color,
)

val Night = Look(
    dark = true,
    bed = Color(0xFF1E2224), onBed = Color(0xFFE9EDEB), quiet = Color(0xFFA0AAAC), bedPencil = Color(0xFF8CC3EE),
    slug = listOf(Color(0xFF99A3A5), Color(0xFF5A6365), Color(0xFF495153), Color(0xFF2A2F31)),
    face = Color(0xFFD3DADA), faceShade = Color(0xFF1B1F20), faceLight = Color(0x00000000), shine = Color(0x66FFFFFF),
    paper = Color(0xFFF1F3EE), ink = Color(0xFF121414), inkQuiet = Color(0xFF565F61), pencil = Color(0xFF0B5F9C),
    sheet = Color(0xFF16191A), onSheet = Color(0xFFE9EDEB), sheetQuiet = Color(0xFF98A2A4), sheetPencil = Color(0xFF8CC3EE), rule = Color(0xFF394042),
)

val Day = Look(
    dark = false,
    bed = Color(0xFFC3C9CA), onBed = Color(0xFF141717), quiet = Color(0xFF465053), bedPencil = Color(0xFF064A7D),
    slug = listOf(Color(0xFFF4F7F7), Color(0xFFD3DADB), Color(0xFFC1C9CB), Color(0xFF939DA0)),
    face = Color(0xFF394244), faceShade = Color(0x00000000), faceLight = Color(0xFFF2F6F6), shine = Color(0xB3FFFFFF),
    paper = Color(0xFFFCFDFA), ink = Color(0xFF121414), inkQuiet = Color(0xFF565F61), pencil = Color(0xFF0B5F9C),
    sheet = Color(0xFFE6EAE8), onSheet = Color(0xFF141717), sheetQuiet = Color(0xFF566063), sheetPencil = Color(0xFF07578F), rule = Color(0xFFB3BCBC),
)

val LocalLook = staticCompositionLocalOf { Night }
val LocalStill = staticCompositionLocalOf { false }

val Gothic = FontFamily(Font(R.font.league_gothic))
val Clarendon = FontFamily(Font(R.font.besley, FontWeight.Normal), Font(R.font.besley_bold, FontWeight.Bold))
val Grotesk = FontFamily(Font(R.font.schibsted, FontWeight.Normal), Font(R.font.schibsted_bold, FontWeight.Bold))

object Type {
    val mast = TextStyle(fontFamily = Gothic, fontSize = 72.sp, lineHeight = 66.sp, lineBreak = LineBreak.Heading)
    val head = TextStyle(fontFamily = Gothic, fontSize = 40.sp, lineHeight = 40.sp, lineBreak = LineBreak.Heading)
    val name = TextStyle(fontFamily = Gothic, fontSize = 30.sp, lineHeight = 32.sp)
    val read = TextStyle(fontFamily = Clarendon, fontSize = 18.sp, lineHeight = 26.sp, lineBreak = LineBreak.Paragraph)
    val body = TextStyle(fontFamily = Grotesk, fontSize = 16.sp, lineHeight = 23.sp, lineBreak = LineBreak.Paragraph)
    val label = TextStyle(fontFamily = Grotesk, fontSize = 14.sp, lineHeight = 19.sp)
    val press = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp)
}

@Composable
fun Dress(content: @Composable () -> Unit) {
    val context = LocalContext.current
    fun animationsOff() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var still by remember(context) { mutableStateOf(animationsOff()) }
    LifecycleResumeEffect(context) {
        still = animationsOff()
        onPauseOrDispose {}
    }
    CompositionLocalProvider(LocalLook provides if (isSystemInDarkTheme()) Night else Day, LocalStill provides still, LocalIndication provides Smudge, content = content)
}

/** Slots an app fills in later are printed as a rule, like the gaps in a form. */
fun String.shown() = replace(BLANK.toString(), "____")

fun String.spoken(blank: String) = replace(BLANK.toString(), blank)
