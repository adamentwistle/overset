package app.overset

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobParameters
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.BitmapFactory
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import overset.core.BLANK
import overset.core.Kept

private const val FIXTURE = "app.overset.fixture"

/** Runs the real shop and the real pages against two versions of a small test app. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-420dpi")
class ShopTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val packages get() = shadowOf(context.packageManager)

    private fun file(name: String) = File(javaClass.getResource("/$name")!!.toURI())
    private fun install(version: Int, app: String = FIXTURE, from: File = file("fixture-$version.apk")) = packages.installPackage(PackageInfo().apply {
        packageName = app; versionName = "$version.0"; longVersionCode = version.toLong(); lastUpdateTime = version.toLong()
        applicationInfo = ApplicationInfo().apply { packageName = app; nonLocalizedLabel = "Parcels"; publicSourceDir = from.path; sourceDir = from.path }
    })
    private fun texts(shop: Shop) = runBlocking { shop.tray(FIXTURE) }.map { it.text }.toSet()

    @Test fun theFirstReadingIsABaselineAndAnUpdateIsNews() = runBlocking {
        install(1)
        val shop = Shop(context)
        assertEquals(emptyList(), shop.read())
        assertEquals(setOf("This sentence never changes.", "Sorry, we could not find your parcel.", "You can turn this off at any time.", "Your free trial ends in $BLANK days."), texts(shop))
        assertEquals(emptyList(), shop.read())
        install(2)
        val r = shop.read().single().revision
        assertEquals(setOf("Your parcel was opened by customs.", "INTERNAL: for testing only, do not ship."), r.added.map { it.text }.toSet())
        assertEquals(setOf("We could not find your parcel. Try tracking it again.", "Your free trial ends tomorrow."), r.changed.map { it.after }.toSet())
        assertEquals(listOf("You can turn this off at any time."), r.removed.map { it.text })
        assertEquals(1, shop.state.value.unseen)
        shop.markSeen()
        assertEquals(0, shop.state.value.unseen)
        // A fresh start finds the same things on disk.
        val again = Shop(context).also { it.open() }.state.value
        assertEquals(shop.state.value.proofs, again.proofs)
        assertEquals(shop.state.value.apps, again.apps)
        assertEquals(0, again.unseen)
    }

    @Test fun aNewPhoneLanguageIsNotAnUpdate() = runBlocking {
        install(1)
        val shop = Shop(context); shop.read()
        RuntimeEnvironment.setQualifiers("+de-rDE")
        assertEquals(emptyList(), shop.read())
        assertEquals("de-DE", shop.state.value.apps.first { it.app == FIXTURE }.languages)
    }

    @Test fun removedAppsLeaveAndDamagedOnesAreNamed() = runBlocking {
        install(1)
        val broken = File.createTempFile("broken", ".apk").apply { writeBytes(ByteArray(5000) { 7 }); deleteOnExit() }
        install(1, "app.broken", broken)
        val shop = Shop(context); shop.read()
        assertEquals(listOf("Parcels"), shop.state.value.unreadable)
        assertTrue(texts(shop).isNotEmpty())
        packages.removePackage(FIXTURE)
        shop.read()
        assertFalse(shop.state.value.apps.any { it.app == FIXTURE })
        assertTrue(texts(shop).isEmpty())
    }

    @Test fun searchNeedsEveryWordAndIgnoresCase() = runBlocking {
        install(1)
        val shop = Shop(context); shop.read()
        assertEquals(listOf("Sorry, we could not find your parcel."), shop.search(" PARCEL sorry ").last().lines.map { it.text })
        assertEquals(0, shop.search("xyzzy").last().total)
        assertEquals(0, shop.search("   ").last().total)
        assertEquals(0, shop.search("[(*").last().total)
    }

    @Test fun keptLinesSurviveARestart() = runBlocking {
        val shop = Shop(context); shop.open()
        val k = Kept("a", "A", "Keep me here", 1)
        shop.setKept { listOf(k) + it }
        assertEquals(listOf(k), Shop(context).also { it.open() }.state.value.kept)
    }

    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    private fun until(m: SemanticsMatcher) = ui.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { ui.onAllNodes(hasText(text)).onFirst().performClick(); ui.waitForIdle() }
    private fun line() = ui.onNode(slider).fetchSemanticsNode().config.let { it[SemanticsProperties.ContentDescription].first() to it[SemanticsProperties.ProgressBarRangeInfo].current.toInt() }
    private fun open(body: (ActivityScenario<MainActivity>) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { start(); tap("Tray"); until(slider); body(it) }
    private fun start() { until(hasText("Start")); tap("Start") }
    private fun back(s: ActivityScenario<MainActivity>) { s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
    private fun shows(text: String) = ui.onAllNodes(hasText(text) or hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()
    private fun key(k: Key) { ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus)).onFirst().performKeyInput { pressKey(k) }; ui.waitForIdle() }

    @Test fun keysAndScreenReadersMoveOneLineAtATime() {
        install(1)
        open {
            assertEquals(0, line().second)
            key(Key.DirectionDown); assertEquals(1, line().second)
            key(Key.MoveEnd); assertEquals(3, line().second)
            key(Key.DirectionDown); assertEquals(3, line().second)
            key(Key.K); assertEquals(2, line().second)
            key(Key.MoveHome); assertEquals(0, line().second)
            ui.onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }; ui.waitForIdle()
            assertEquals(1, line().second)
            key(Key.B); ui.waitUntil(20_000) { context.shop.state.value.kept.size == 1 }
        }
    }

    @Test fun aLineCanBeKeptRemovedAndBroughtBack() {
        install(1)
        open {
            val text = line().first
            tap("Keep")
            ui.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Kept"))).onFirst().performClick(); ui.waitForIdle()
            ui.onNode(hasText(text.replace("blank", "____"))).assertIsDisplayed()
            tap("Remove"); until(hasText("Nothing kept yet."))
            tap("Undo"); until(hasText(text.replace("blank", "____")))
        }
    }

    @Test fun backClosesOneStepAtATimeAndRotationKeepsThePlace() {
        install(1)
        open { s ->
            key(Key.DirectionDown); key(Key.DirectionDown)
            val place = line()
            s.recreate(); until(slider)
            assertEquals(place, line())
            tap("Settings"); tap("Tray"); until(slider)
            assertEquals(place, line())
            tap("All apps"); tap("Parcels"); until(slider)
            tap("Sorry"); assertEquals("Sorry, we could not find your parcel.", line().first)
            back(s); until(slider); assertTrue(ui.onAllNodes(hasText("4 lines")).fetchSemanticsNodes().isNotEmpty()); assertTrue(ui.onAllNodes(hasText("All apps")).fetchSemanticsNodes().isEmpty())
            back(s); until(hasText("All apps"))
            tap("Backstage"); ui.onNode(hasText("No lines like that here.")).assertIsDisplayed()
            back(s); until(slider)
            back(s); assertTrue(shows("Watching 1 app"))
        }
    }

    @Test fun anExampleStandsInUntilTheFirstRealUpdate() {
        install(1)
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            start()
            assertTrue(shows("Example")); assertTrue(shows("Watching 1 app"))
            val example = "Reworded. Before: Free returns for 30 days.\nNow: Free returns for 14 days.\nThe number went from 30 to 14."
            assertTrue(shows(example))
            // An example is not news, and nothing in it can be opened.
            assertEquals(0, context.shop.state.value.unseen); assertEquals(emptyList(), context.shop.state.value.proofs)
            ui.onNode(hasContentDescription(example)).assertHasNoClickAction()
            install(2); tap("Look for updates now"); until(hasText("2 new, 2 reworded, 1 taken out"))
            assertFalse(shows("Example")); assertFalse(shows(example))
            until(hasContentDescription("Reworded. Before: Sorry, we could not find your parcel.\nNow: We could not find your parcel. Try tracking it again.\nIt no longer reads like an apology."))
            assertTrue(shows("Reworded. Before: Your free trial ends in blank days.\nNow: Your free trial ends tomorrow.\nIt mentions money. The words changed. Overset can’t tell if the meaning did."))
            assertEquals(1, context.shop.state.value.unseen)
            // This is the first page, so putting the phone away counts as having seen it.
            s.moveToState(Lifecycle.State.CREATED); assertEquals(0, context.shop.state.value.unseen)
        }
    }

    @Test fun aLineOpenedFromAnUpdateLeadsBackToIt() {
        install(1); runBlocking { context.shop.read() }; install(2); runBlocking { context.shop.read() }
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            start(); tap("Updates")
            ui.onNode(hasContentDescription("Your free trial ends tomorrow", substring = true)).performClick(); until(slider)
            assertEquals("Your free trial ends tomorrow.", line().first)
            back(s); assertTrue(shows("2 new, 2 reworded, 1 taken out"))
        }
    }

    @Test fun searchResultsOpenAtTheirLine() {
        install(1)
        open {
            tap("Search"); ui.onNode(hasSetTextAction()).performTextInput("parcel"); until(hasText("Sorry, we could not find your parcel."))
            tap("Sorry, we could not find your parcel."); until(slider)
            assertEquals("Sorry, we could not find your parcel.", line().first)
            tap("Search"); ui.onNode(hasSetTextAction()).performTextInput("qqqq"); until(hasText("No app says that."))
        }
    }

    @Test fun everythingYouCanPressIsNamedAndBigEnough() {
        install(1); runBlocking { context.shop.read() }; install(2)
        open {
            for (page in listOf("Tray", "Updates", "Search", "Kept", "Settings")) {
                ui.onAllNodes(hasText(page) or SemanticsMatcher("named $page") { n -> n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { it.startsWith(page) } }).onFirst().performClick()
                ui.waitForIdle()
                val nodes = ui.onAllNodes(hasClickAction()).fetchSemanticsNodes()
                assertTrue(nodes.size >= 5, page)
                for (n in nodes) {
                    val named = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.isNotEmpty() || n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.isNotEmpty()
                    assertTrue(named, "$page: nameless $n")
                    // Rows at the edge of a list are cut off by it, so their own size counts too.
                    assertTrue(maxOf(n.touchBoundsInRoot.height, n.size.height.toFloat()) >= 47 * 2.625f, "$page: ${n.config} is ${n.touchBoundsInRoot.height / 2.625f} dp tall")
                }
            }
        }
    }

    @Test fun aFreshTrayRollsInAndStopsOnItsFirstLine() = runBlocking {
        val tray = TrayState(40, 0, rollIn = true)
        tray.sizeOf(50f)
        assertEquals(7, tray.line)
        tray.arrive(still = true)
        assertEquals(0f, tray.position)
        assertFalse(tray.arriving)
        assertFalse(TrayState(5, 0, rollIn = true).arriving)
    }

    /** Runs the daily check and returns what it posted. */
    private fun nightShift(): List<Notification> {
        val service = Robolectric.buildService(NightShift::class.java).create().get()
        service.onStartJob(Shadow.newInstanceOf(JobParameters::class.java))
        val end = System.currentTimeMillis() + 20_000
        while (!shadowOf(service).isJobFinished && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(shadowOf(service).isJobFinished)
        return shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications
    }

    @Test fun theDailyCheckSpeaksOnlyWhenAskedAndAllowed() {
        install(1); runBlocking { context.shop.read() }
        install(2); assertEquals(0, nightShift().size)
        context.shop.tellMe = true
        assertEquals(0, nightShift().size)
        install(1).also { packages.getInternalMutablePackageInfo(FIXTURE).longVersionCode = 3 }
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        assertEquals(0, nightShift().size)
        install(2).also { packages.getInternalMutablePackageInfo(FIXTURE).longVersionCode = 4 }
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        val said = nightShift().single().extras
        assertEquals("Parcels changed what it says", said.getString(Notification.EXTRA_TITLE))
        assertTrue(said.getString(Notification.EXTRA_TEXT)!!.isNotEmpty())
    }

    @Test fun sharingHandsOverAPictureAndItsWords() {
        install(1)
        open {
            val text = line().first.replace("blank", "____")
            tap("Share")
            var sent: Intent? = null
            ui.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); sent = sent ?: shadowOf(context).nextStartedActivity; sent != null }
            val inner = sent!!.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
            assertTrue(text in inner.getStringExtra(Intent.EXTRA_TEXT)!!)
            val slip = File(context.cacheDir, "slips").listFiles()!!.single()
            assertEquals(1200, BitmapFactory.decodeFile(slip.path).width)
        }
    }
}
