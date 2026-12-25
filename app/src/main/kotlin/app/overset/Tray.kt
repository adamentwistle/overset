package app.overset

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.text.LineBreaker
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

/**
 * Where the tray stands under the press. [position] counts in lines, so 12.5 is halfway between
 * the thirteenth line and the one after it.
 */
@Stable
class TrayState(val count: Int, start: Int, rollIn: Boolean = false) {
    /** True while a fresh tray is still rolling in to its first line. */
    var arriving by mutableStateOf(rollIn && count > ROLL_IN * 2)
        private set
    var position by mutableFloatStateOf(if (arriving) start + ROLL_IN else start.toFloat())
        private set
    var speed = 0f
    val line by derivedStateOf { position.roundToInt().coerceIn(0, maxOf(0, count - 1)) }
    private var slug = 1f

    val scroll = ScrollableState { delta ->
        val before = position
        position = (position - delta / slug).coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
        (before - position) * slug
    }

    fun sizeOf(slugPx: Float) { slug = slugPx }

    suspend fun goTo(target: Int, still: Boolean) {
        val end = target.coerceIn(0, maxOf(0, count - 1))
        scroll.scroll(MutatePriority.UserInput) {
            if (still || abs(end - position) > 60) {
                scrollBy((position - end) * slug)
                return@scroll
            }
            travel(end, 0f)
        }
        speed = 0f
    }

    /** A new tray slides in under the press, which shows at a glance that it moves. */
    suspend fun arrive(still: Boolean) {
        if (!arriving) return
        val home = (position - ROLL_IN).roundToInt()
        try {
            scroll.scroll {
                if (!still) AnimationState(position).animateTo(home.toFloat(), spring(Spring.DampingRatioNoBouncy, 42f)) {
                    speed = this.velocity
                    scrollBy((position - value) * slug)
                }
                scrollBy((position - home) * slug)
            }
        } finally {
            speed = 0f
            arriving = false
        }
    }

    /** Rolls to a line like something heavy: quick to answer, no wobble at the end. */
    private suspend fun ScrollScope.travel(end: Int, velocity: Float) {
        AnimationState(position, velocity).animateTo(end.toFloat(), spring(Spring.DampingRatioNoBouncy, 380f)) {
            speed = this.velocity
            scrollBy((position - value) * slug)
        }
        scrollBy((position - end) * slug)
    }

    /** A flick keeps rolling, then always comes to rest with one line squarely under the press. */
    fun fling(decay: DecayAnimationSpec<Float>) = object : FlingBehavior {
        override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
            var last = 0f
            var left = -initialVelocity / slug
            if (abs(initialVelocity) > 250f) {
                AnimationState(0f, initialVelocity).animateDecay(decay) {
                    val used = scrollBy(value - last)
                    last = value
                    left = -velocity / slug
                    speed = left
                    if (abs(left) < 7f || abs(used) < 0.01f && abs(velocity) > 1f) cancelAnimation()
                }
            }
            val end = (position + left * 0.09f).roundToInt().coerceIn(0, maxOf(0, count - 1))
            travel(end, left)
            speed = 0f
            return 0f
        }
    }

    private companion object { const val ROLL_IN = 7f }
}

/** Sets the printed line as large as the paper allows. */
private class Press(context: Context, private val scale: Density, private val look: Look, private val width: Int, private val room: Int) {
    private val gothic = context.resources.getFont(R.font.league_gothic)
    private val set = LruCache<String, StaticLayout>(48)
    private val sizes = (if (width > with(scale) { 560.dp.toPx() }) listOf(132f, 112f, 92f) else emptyList()) + listOf(76f, 66f, 58f, 50f, 43f, 37f, 32f, 28f, 24f)

    fun layout(text: String): StaticLayout = set[text] ?: compose(text.shown()).also { set.put(text, it) }

    private fun compose(text: String): StaticLayout {
        for ((i, size) in sizes.withIndex()) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = gothic; color = look.ink.toArgb()
                textSize = with(scale) { size.dp.toPx() * fontScale.coerceIn(1f, 1.5f) }
            }
            val longestWord = text.split(' ').maxOf { paint.measureText(it) }
            val last = i == sizes.lastIndex
            if (longestWord > width && !last) continue
            val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setIncludePad(false).setLineSpacing(0f, 0.86f)
                .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            if (last) {
                val lines = maxOf(1, (room / (textHeight(paint) * 0.86f)).toInt())
                builder.setMaxLines(lines).setEllipsize(android.text.TextUtils.TruncateAt.END)
            }
            val made = builder.build()
            if (last || made.height <= room && made.lineCount <= 5) return made
        }
        error("The last size always fits")
    }

    private fun textHeight(paint: TextPaint) = paint.fontMetrics.let { it.descent - it.ascent }
}

/** Which way the phone leans, from -1 to 1, so the metal can catch the light. Rests when still. */
@Composable
private fun rememberLean(still: Boolean): State<Float> {
    val lean = remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(still, owner) {
        if (still) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val sensors = context.getSystemService(SensorManager::class.java)
            val gravity = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@repeatOnLifecycle
            var smooth = 0f
            val ear = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    smooth += ((event.values[0] / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f) - smooth) * 0.18f
                    if (abs(smooth - lean.floatValue) > 0.008f) lean.floatValue = smooth
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensors.registerListener(ear, gravity, SensorManager.SENSOR_DELAY_UI)
            try { awaitCancellation() } finally { sensors.unregisterListener(ear) }
        }
    }
    return lean
}

val SLUG = 28.dp
/** What stands under the line on the paper: two lines of notes and the row of buttons. */
@Composable
fun footHeight() = 58.dp + with(LocalDensity.current) { (Type.label.lineHeight * 2).toDp() }

/**
 * The signature of the app: rows of cast type, mirrored as real type is, rolling under a press.
 * The line under the press turns over and prints itself.
 */
@Composable
fun Tray(lines: List<TrayLine>, state: TrayState, ticks: Boolean, modifier: Modifier = Modifier, onPaper: @Composable (TrayLine) -> Unit) {
    val look = LocalLook.current
    val still = LocalStill.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val lean = rememberLean(still)
    val decay = rememberSplineBasedDecay<Float>()
    val turn = remember(state) { Animatable(1f) }
    // Coming back to a tray, everything above your place has been read.
    val read = remember(state) { (if (state.arriving) IntRange.EMPTY else 0..state.line).toHashSet() }

    LaunchedEffect(state, ticks) {
        var first = true
        var lastTick = 0L
        var last = state.line
        var rollingIn = state.arriving
        snapshotFlow { state.line }.collect { line ->
            // Lines that went by while the tray rolled in have not been read. On a slow phone their
            // last step can arrive after the roll has ended.
            if (rollingIn) last = line
            rollingIn = state.arriving
            if (!rollingIn) for (passed in minOf(line, last)..maxOf(line, last)) read += passed
            last = line
            val fast = abs(state.speed) > 14f
            if (first || still || fast) launch { turn.snapTo(1f) }
            else launch { turn.snapTo(0f); turn.animateTo(1f, spring(0.82f, 520f)) }
            val now = SystemClock.uptimeMillis()
            if (!first && ticks && !state.arriving && now - lastTick > 22) {
                lastTick = now
                view.performHapticFeedback(
                    if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK,
                )
            }
            first = false
        }
    }

    LaunchedEffect(state) {
        state.arrive(still)
        read += state.line
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        val slug = with(density) { SLUG.toPx() }
        val foot = footHeight()
        val footPx = with(density) { foot.toPx() }
        val side = with(density) { 20.dp.toPx() }
        val head = with(density) { 14.dp.toPx() }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val measure = minOf(width - 2 * side, with(density) { 720.dp.toPx() }).toInt().coerceAtLeast(1)
        val room = (height * 0.62f - footPx - head).toInt().coerceAtLeast(1)
        state.sizeOf(slug)
        val press = remember(look, measure, room, density) { Press(context, density, look, measure, room) }

        fun paperHeight(line: Int) = press.layout(lines[line].text).height + head + footPx
        fun paper(): Pair<Float, Float> {
            val at = state.position.toInt().coerceIn(0, lines.lastIndex)
            val part = state.position - at
            val next = minOf(at + 1, lines.lastIndex)
            val ease = part * part * (3 - 2 * part)
            val h = paperHeight(at) * (1 - ease) + paperHeight(next) * ease
            val top = ((height - h) * 0.44f)
            return top to top + h
        }

        val of = stringResource(R.string.line_of, number(state.line + 1), number(lines.size), lines[state.line].label)
        val nextLabel = stringResource(R.string.next_line)
        val backLabel = stringResource(R.string.previous_line)
        val spoken = lines[state.line].text.spoken(stringResource(R.string.blank))
        fun step(by: Int): Boolean { scope.launch { state.goTo(state.line + by, true) }; return true }

        val metal = remember(look, slug, width) { Metal(context, density, look, slug, width) }
        Canvas(
            Modifier.fillMaxSize()
                .semantics(mergeDescendants = true) {
                    contentDescription = spoken
                    stateDescription = of
                    progressBarRangeInfo = ProgressBarRangeInfo(state.line.toFloat(), 0f..maxOf(1f, lines.lastIndex.toFloat()))
                    // Screen readers move sliders in big jumps. One swipe here is one line.
                    setProgress { to -> if (to == state.line.toFloat()) false else step(if (to > state.line) 1 else -1) }
                    customActions = listOf(CustomAccessibilityAction(nextLabel) { step(1) }, CustomAccessibilityAction(backLabel) { step(-1) })
                }
                .scrollable(state.scroll, Orientation.Vertical, flingBehavior = remember(state, decay) { state.fling(decay) })
                .pointerInput(state, lines, height) {
                    detectTapGestures { tap ->
                        val (top, bottom) = paper()
                        val by = when {
                            tap.y < top -> -(((top - tap.y) / slug).toInt() + 1)
                            tap.y > bottom -> ((tap.y - bottom) / slug).toInt() + 1
                            else -> 0
                        }
                        if (by != 0 && state.line + by in lines.indices) scope.launch { state.goTo(state.line + by, still) }
                    }
                },
        ) {
            val (top, bottom) = paper()
            val at = state.position.toInt().coerceIn(0, lines.lastIndex)
            val part = state.position - at
            drawRect(look.bed)
            drawIntoCanvas { canvas ->
                val c = canvas.nativeCanvas
                metal.light(lean.value)
                var y = top - part * slug
                var i = at
                while (y > -slug) { metal.draw(c, y, lines.getOrNull(i)?.text, i in read); i--; y -= slug }
                y = bottom - part * slug
                i = at + 1
                while (y < size.height) { metal.draw(c, y, lines.getOrNull(i)?.text, i in read); i++; y += slug }
            }
            // The press casts a shadow on the metal on both sides of the paper.
            val cast = 14.dp.toPx()
            val shade = Color.Black.copy(alpha = if (look.dark) 0.45f else 0.22f)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, shade), top - cast, top), Offset(0f, top - cast), Size(size.width, cast))
            drawRect(Brush.verticalGradient(listOf(shade, Color.Transparent), bottom, bottom + cast), Offset(0f, bottom), Size(size.width, cast))
            drawRect(look.paper, Offset(0f, top), Size(size.width, bottom - top))
            drawIntoCanvas { canvas ->
                val c = canvas.nativeCanvas
                val layout = press.layout(lines[state.line].text)
                val facing = -cos(turn.value * PI.toFloat())
                c.withClip(0f, top, size.width, bottom - footPx) {
                    translate(side, top + head)
                    scale(facing, 1f, (0 until layout.lineCount).maxOf { layout.getLineWidth(it) } / 2f, 0f)
                    layout.draw(this)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(foot).offset { IntOffset(0, (paper().second - footPx).roundToInt()) }) { onPaper(lines[state.line]) }
    }
}

/** Draws one slug of cast metal with its mirrored letters standing up from it. */
class Metal(context: Context, density: Density, private val look: Look, private val slug: Float, private val width: Int) {
    private val gap = with(density) { 1.5.dp.toPx() }
    private val rise = with(density) { 0.75.dp.toPx() }
    private val side = with(density) { 20.dp.toPx() }
    private val body = Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, slug - gap, look.slug.map { it.toArgb() }.toIntArray(), floatArrayOf(0f, 0.11f, 0.84f, 1f), Shader.TileMode.CLAMP,
        )
    }
    private val face = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.resources.getFont(R.font.besley_bold)
        textSize = with(density) { 13.dp.toPx() }
        color = look.face.toArgb()
    }
    private val under = TextPaint(face).apply { color = (if (look.dark) look.faceShade else look.faceLight).toArgb() }
    private val beam = width * 0.55f
    private val shine = LinearGradient(
        -beam, 0f, beam, 0f, intArrayOf(0, look.shine.toArgb(), 0), null, Shader.TileMode.CLAMP,
    )
    private val gloss = Paint().apply { shader = shine }
    private val move = Matrix()
    private val base = (slug - gap) / 2 - (face.fontMetrics.ascent + face.fontMetrics.descent) / 2
    private val fits = LruCache<String, String>(200)

    fun light(lean: Float) {
        move.setTranslate(width * (0.5f - lean * 1.1f), 0f)
        shine.setLocalMatrix(move)
    }

    private fun visible(text: String) = fits[text] ?: text.shown().let { s ->
        val n = face.breakText(s, true, width.toFloat(), null)
        s.take(n).also { fits.put(text, it) }
    }

    fun draw(c: android.graphics.Canvas, y: Float, text: String?, read: Boolean) = c.withTranslation(0f, y) {
        // Past either end of the tray lie blank slugs, which printers call furniture.
        body.alpha = if (text == null) 110 else 255
        drawRect(0f, 0f, width.toFloat(), slug - gap, body)
        gloss.alpha = 90
        drawRect(0f, 0f, width.toFloat(), slug - gap, gloss)
        if (text == null) return@withTranslation
        gloss.alpha = 255
        drawRect(0f, 0f, width.toFloat(), rise * 1.6f, gloss)
        // Lines that have been printed stay the right way round: they have been said now.
        if (!read) scale(-1f, 1f, width / 2f, 0f)
        val s = visible(text)
        drawText(s, side, base + rise, under)
        drawText(s, side, base, face)
    }
}

/** Figures follow the language of the labels around them, which is English. */
fun number(n: Int): String = NumberFormat.getIntegerInstance(Locale.ENGLISH).format(n)
