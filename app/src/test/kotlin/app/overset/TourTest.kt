package app.overset

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.graphics.toArgb
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Walks through every page of the real app with real app files and saves what it looks like. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-420dpi")
class TourTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val apps = File(System.getProperty("tour.apps").orEmpty())
    private val out = File(System.getProperty("tour.out").orEmpty())

    @Before fun needsApps() = assumeTrue(apps.isDirectory)

    private fun install(name: String, version: String, file: File) {
        val pm = shadowOf(ApplicationProvider.getApplicationContext<Application>().packageManager)
        pm.installPackage(PackageInfo().apply {
            packageName = name; versionName = version; longVersionCode = version.toLongOrNull() ?: 1; lastUpdateTime = longVersionCode
            applicationInfo = ApplicationInfo().apply { packageName = name; nonLocalizedLabel = this@TourTest.label(name); publicSourceDir = file.path; sourceDir = file.path }
        })
    }
    private fun label(name: String) = name.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    private fun installAll(androidVersion: String) = apps.listFiles()!!.filter { it.name.endsWith(".apk") }.forEach {
        val (name, version) = it.name.removeSuffix(".apk").split("@")
        if (name != "android" || version == androidVersion) install(name, version, it)
    }

    private fun shot(scenario: ActivityScenario<MainActivity>, name: String) {
        ui.waitForIdle()
        scenario.onActivity { a ->
            val v = a.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            out.mkdirs(); File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    private fun until(m: SemanticsMatcher) = ui.waitUntil(60_000) { shadowOf(Looper.getMainLooper()).idle(); ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { ui.onAllNodes(hasText(text)).onFirst().performClick(); ui.waitForIdle() }

    private fun tour(prefix: String) {
        installAll("16")
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            until(hasText("Start")); shot(s, "$prefix-1-opening")
            tap("Start"); shot(s, "$prefix-1b-waiting"); tap("Tray"); until(slider); shot(s, "$prefix-2-tray")
            ui.onNode(slider).performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.45f, durationMillis = 400) }
            shot(s, "$prefix-3-rolled"); tap("Keep")
            ui.onNode(slider).performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.3f, durationMillis = 60) }
            shot(s, "$prefix-4-flung"); tap("Keep")
            for ((i, d) in listOf("Trouble", "No way back", "Sorry", "Backstage").withIndex()) { tap(d); shot(s, "$prefix-5-drawer$i") }
            tap("Everything")
            tap("Kept"); shot(s, "$prefix-6-kept")
            tap("Remove"); shot(s, "$prefix-6-removed")
            tap("Updates")
            installAll("17")
            tap("Look for updates now"); until(hasText("16 to 17", substring = true)); shot(s, "$prefix-8-updates")
            tap("Search"); shot(s, "$prefix-9-search")
            ui.onNode(hasSetTextAction()).performTextInput("deleted"); until(hasText("lines", substring = true)); shot(s, "$prefix-9-found")
            tap("Settings"); shot(s, "$prefix-10-settings")
            tap("Tray"); tap("All apps"); shot(s, "$prefix-11-picker")
        }
    }

    @Test fun night() { RuntimeEnvironment.setQualifiers("+night"); tour("night") }
    @Test fun day() = tour("day")

    /** The same pages where space is short, wide, or the text is set to its largest size. */
    private fun squeeze(prefix: String) {
        installAll("16")
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            until(hasText("Start")); shot(s, "$prefix-1"); tap("Start"); shot(s, "$prefix-3"); tap("Tray"); until(slider); shot(s, "$prefix-2"); tap("Search"); shot(s, "$prefix-4"); tap("Settings"); shot(s, "$prefix-5")
        }
    }
    @Config(qualifiers = "w320dp-h533dp-320dpi") @Test fun small() = squeeze("small")
    @Config(qualifiers = "w891dp-h411dp-land-320dpi") @Test fun land() = squeeze("land")
    @Config(qualifiers = "w1280dp-h800dp-land-night-160dpi") @Test fun tablet() = squeeze("tablet")
    @Config(qualifiers = "w412dp-h915dp-320dpi", fontScale = 2f) @Test fun big() = squeeze("big")

    @Config(qualifiers = "ar-rEG-ldrtl-w412dp-h915dp-320dpi") @Test fun arabic() = squeeze("arabic")
    @Config(qualifiers = "de-rDE-w412dp-h915dp-320dpi") @Test fun german() = squeeze("german")

    /** Two hundred apps and well over a hundred thousand lines. */
    @Test fun many() {
        val table = apps.listFiles()!!.first { it.name == "android@16.apk" }
        for (i in 1..200) install("com.example.app$i", "1", table)
        val start = System.nanoTime()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            until(hasText("Start")); println("TIME read ${(System.nanoTime() - start) / 1_000_000} ms"); shot(s, "many-1")
            tap("Start"); tap("Tray"); until(slider); shot(s, "many-2")
            tap("Search"); ui.onNode(hasSetTextAction()).performTextInput("the")
            val t = System.nanoTime(); until(hasText("lines", substring = true)); shot(s, "many-3"); println("TIME search ${(System.nanoTime() - t) / 1_000_000} ms")
            tap("Tray"); tap("All apps"); shot(s, "many-4")
        }
    }

    /** Frames of a fresh tray rolling in, 48 ms apart. */
    @Test fun arrival() {
        installAll("16")
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            until(hasText("Start")); tap("Start")
            ui.mainClock.autoAdvance = false
            ui.onAllNodes(hasText("Tray")).onFirst().performClick()
            for (i in 0 until 18) {
                Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle(); ui.mainClock.advanceTimeBy(48)
                s.onActivity { a -> val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File(out.apply { mkdirs() }, "arrive-%02d.png".format(i)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
        }
    }

    /** Frames of one line turning over, 16 ms apart. */
    @Test fun frames() {
        installAll("16")
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            until(hasText("Start")); tap("Start"); tap("Tray"); until(slider)
            ui.mainClock.autoAdvance = false
            ui.onNode(slider).performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.8f - 90f, durationMillis = 200) }
            for (i in 0 until 16) {
                ui.mainClock.advanceTimeBy(32)
                s.onActivity { a -> val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File(out.apply { mkdirs() }, "frame-%02d.png".format(i)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
        }
    }

    /** The launcher icon in the shapes phones use, plus its one-colour version. */
    @Test fun icon() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val icon = context.getDrawable(R.mipmap.ic_launcher) as android.graphics.drawable.AdaptiveIconDrawable
        val full = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888)
        // The visible part of an adaptive icon is the middle two thirds of its layers.
        for (layer in listOf(icon.background, icon.foreground)) { layer.setBounds(-192, -192, 960, 960); layer.draw(Canvas(full)) }
        val sheet = Bitmap.createBitmap(768 * 3 + 200, 868, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet); c.drawColor(0xFFDDE3E8.toInt())
        fun cut(x: Float, r: Float, b: Bitmap) { val p = android.graphics.Paint(3); p.shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP); c.save(); c.translate(x, 50f); c.drawRoundRect(0f, 0f, 768f, 768f, r, r, p); c.restore() }
        cut(50f, 384f, full); cut(868f, 200f, full)
        val mono = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCFE0EC.toInt()) }
        icon.monochrome!!.apply { setTint(0xFF1C3A50.toInt()); setBounds(-192, -192, 960, 960); draw(Canvas(mono)) }
        cut(1686f, 384f, mono)
        out.mkdirs()
        File(out, "icons.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(out, "icon.png").outputStream().use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The picture at the top of the README, set in the app's own metal and type. */
    @Test @Config(qualifiers = "w640dp-h320dp-land-320dpi") fun banner() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val density = androidx.compose.ui.unit.Density(2f)
        val slug = 80f
        val picture = Bitmap.createBitmap(1280, 640, Bitmap.Config.ARGB_8888)
        val c = Canvas(picture)
        c.drawColor(Night.bed.toArgb())
        val metal = Metal(context, androidx.compose.ui.unit.Density(3f), Night, slug, 1280)
        metal.light(0.1f)
        val lines = listOf("We may share your location with delivery partners.", "Sorry, we could not find your parcel.", null, null, null, null, "You can turn this off at any time.", "Your free trial ends tomorrow.")
        lines.forEachIndexed { i, line -> if (line != null) metal.draw(c, i * slug, line, false) }
        val paper = android.graphics.Paint().apply { color = Night.paper.toArgb() }
        c.drawRect(0f, 2 * slug, 1280f, 6 * slug, paper)
        fun ink(font: Int, size: Float, tint: androidx.compose.ui.graphics.Color) = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = context.resources.getFont(font); textSize = size * density.density / 2; color = tint.toArgb() }
        c.drawText("Overset", 56f, 318f, ink(R.font.league_gothic, 172f, Night.ink))
        c.drawText("See what an update changed in your apps.", 58f, 408f, ink(R.font.besley, 40f, Night.ink))
        out.mkdirs()
        File(out, "banner.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
