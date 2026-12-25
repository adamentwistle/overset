package app.overset

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import overset.core.BadTable
import overset.core.Drawer
import overset.core.Galley
import overset.core.Kept
import overset.core.Proof
import overset.core.SharedLines
import overset.core.interest
import overset.core.loadGalley
import overset.core.loadKept
import overset.core.loadProof
import overset.core.loadRows
import overset.core.readApp
import overset.core.revise
import overset.core.save
import overset.core.saveKept
import overset.core.saveRows

class Overset : Application() {
    val shop by lazy { Shop(this) }
}

val Context.shop get() = (applicationContext as Overset).shop

/** A line as it lies in a tray, with the app it came from. */
data class TrayLine(val app: String, val label: String, val text: String)

data class AppEntry(val app: String, val label: String, val version: String, val build: String, val languages: String, val lines: Int)

/** What is being read right now. [named] is false for parts that have no name of their own, only a package name. */
data class Reading(val done: Int, val of: Int, val label: String, val lines: Int, val apps: Int, val named: Boolean)

data class ShopState(
    val loaded: Boolean = false,
    val reading: Reading? = null,
    /** Sentences found during the last reading, newest last. */
    val latest: List<String> = emptyList(),
    val apps: List<AppEntry> = emptyList(),
    val front: List<TrayLine> = emptyList(),
    val proofs: List<Proof> = emptyList(),
    val kept: List<Kept> = emptyList(),
    val unreadable: List<String> = emptyList(),
    val checkedAt: Long = 0,
    val seenAt: Long = 0,
    val problem: Boolean = false,
) {
    val total get() = apps.sumOf { it.lines }
    val unseen get() = proofs.count { it.at > seenAt }
}

/** Reads the installed apps, keeps what it found, and notices what updates change. */
class Shop(private val context: Context) {
    private val galleys = File(context.filesDir, "galleys")
    private val proofs = File(context.filesDir, "proofs")
    private val index = File(context.filesDir, "index")
    private val front = File(context.filesDir, "front")
    private val keptFile = File(context.filesDir, "kept")
    private val prefs = context.getSharedPreferences("shop", Context.MODE_PRIVATE)
    private val reading = Mutex()
    private val keeping = Mutex()

    private val _state = MutableStateFlow(ShopState())
    val state: StateFlow<ShopState> = _state

    /** Brings back what was saved last time. */
    suspend fun open() = withContext(Dispatchers.IO) {
        if (_state.value.loaded) return@withContext
        val apps = loadRows(index).orEmpty().mapNotNull { r ->
            if (r.size == 6) AppEntry(r[0], r[1], r[2], r[3], r[4], r[5].toIntOrNull() ?: 0) else null
        }
        val lines = loadRows(front).orEmpty().mapNotNull { if (it.size == 3) TrayLine(it[0], it[1], it[2]) else null }
        val found = loadProofs()
        val kept = loadKept(keptFile)
        _state.update {
            it.copy(
                loaded = true, apps = apps, front = arrange(lines), proofs = found, kept = kept,
                checkedAt = prefs.getLong("checked", 0), seenAt = prefs.getLong("seen", 0),
            )
        }
    }

    private fun loadProofs() = proofs.listFiles().orEmpty().filter { !it.name.endsWith(".new") }
        .mapNotNull(::loadProof)
        // Proofs from version 1.0 were saved in an older order.
        .map { it.copy(revision = it.revision.ranked()) }.sortedByDescending { it.at }

    /** Reads every app that is new or was updated. Returns the updates that changed sentences. */
    suspend fun read(): List<Proof> = withContext(Dispatchers.IO) {
        open()
        if (!reading.tryLock()) return@withContext emptyList()
        try {
            readLocked().also { _state.update { s -> s.copy(problem = false) } }
        } catch (e: IOException) {
            Log.w(TAG, "Reading stopped", e)
            _state.update { it.copy(problem = true) }
            emptyList()
        } finally {
            _state.update { it.copy(reading = null) }
            reading.unlock()
        }
    }

    private suspend fun readLocked(): List<Proof> {
        val pm = context.packageManager
        val languages = context.resources.configuration.locales.let { l -> List(l.size()) { l[it].language + "-" + l[it].country } }
        val spoken = languages.joinToString(",")
        val installed = pm.getInstalledPackages(0).filter { it.packageName != context.packageName && it.isApp() }
        val known = _state.value.apps.associateBy { it.app }
        val due = installed.filter { p -> known[p.packageName].let { it == null || it.build != p.build() || it.languages != spoken } }
        val gone = known.keys - installed.mapTo(HashSet()) { it.packageName }
        val now = System.currentTimeMillis()
        val news = ArrayList<Proof>()
        val unreadable = ArrayList<String>()
        val entries = LinkedHashMap(known - gone)
        var lineCount = entries.values.sumOf { it.lines }
        gone.forEach { galley(it).delete() }

        due.forEachIndexed { i, p ->
            currentCoroutineEnsureActive()
            val info = p.applicationInfo ?: return@forEachIndexed
            val label = info.name(p.packageName)
            val lines = try {
                readApp(info.files(), languages)
            } catch (e: BadTable) {
                Log.w(TAG, "Could not read ${p.packageName}: ${e.message}"); unreadable += label; null
            } catch (e: IOException) {
                Log.w(TAG, "Could not open ${p.packageName}: ${e.message}"); unreadable += label; null
            }
            val new = Galley(p.packageName, label, p.versionName.orEmpty(), p.build(), spoken, lines.orEmpty())
            if (lines != null) {
                val old = if (known[p.packageName]?.languages == spoken) loadGalley(galley(p.packageName)) else null
                if (old != null) {
                    val revision = revise(old.lines, new.lines)
                    if (!revision.isEmpty) {
                        val proof = Proof(new.app, label, old.version, new.version, now + i, revision)
                        proof.save(File(proofs, "${new.app}-${now + i}"))
                        news += proof
                    }
                }
                new.save(galley(p.packageName))
                entries[p.packageName] = AppEntry(new.app, label, new.version, new.build, spoken, new.lines.size)
                lineCount += new.lines.size - (known[p.packageName]?.lines ?: 0)
            }
            _state.update { s ->
                val sample = new.lines.map { it.text }.filter { it.length in 20..90 }.sortedByDescending { interest(it, 1) }.take(3)
                s.copy(reading = Reading(i + 1, due.size, label, lineCount, entries.values.count { it.lines > 0 }, label != p.packageName), latest = (s.latest + sample).takeLast(40))
            }
        }

        val apps = entries.values.filter { it.lines > 0 }.sortedBy { it.label.lowercase() }
        // Apps with nothing to say stay in the index, so they are not read again every time.
        if (due.isNotEmpty() || gone.isNotEmpty() || !front.exists()) {
            val lines = pickFront(apps)
            saveRows(front, lines.map { listOf(it.app, it.label, it.text) })
            saveRows(index, entries.values.map { listOf(it.app, it.label, it.version, it.build, it.languages, it.lines.toString()) })
            _state.update { it.copy(front = arrange(lines)) }
        }
        prefs.edit { putLong("checked", now) }
        // The very first reading is the baseline, not news.
        _state.update { it.copy(apps = entries.values.toList(), proofs = if (news.isEmpty()) it.proofs else loadProofs(), unreadable = unreadable, checkedAt = now) }
        return news
    }

    private suspend fun currentCoroutineEnsureActive() = kotlin.coroutines.coroutineContext.ensureActive()

    /** The best lines of every app. Boilerplate that many apps share is left out. */
    private suspend fun pickFront(apps: List<AppEntry>): List<TrayLine> {
        val shared = SharedLines()
        apps.forEach { a -> currentCoroutineEnsureActive(); loadGalley(galley(a.app))?.let { shared.add(it.lines) } }
        val out = ArrayList<TrayLine>()
        val taken = HashSet<String>()
        for (a in apps) {
            currentCoroutineEnsureActive()
            val lines = loadGalley(galley(a.app))?.lines ?: continue
            fun rank(sharing: (String) -> Int) = lines.map { it.text to interest(it.text, sharing(it.text)) }.filter { it.second > 0 }.sortedByDescending { it.second }
            // An app that shares every line with others still gets its say, once.
            val ranked = rank(shared::appsSharing).ifEmpty { rank { 1 } }
            val picks = LinkedHashSet<String>()
            ranked.take(PER_APP).forEach { picks += it.first }
            for (d in Drawer.entries) if (d != Drawer.ALL) ranked.asSequence().filter { d.holds(it.first) }.take(PER_DRAWER).forEach { picks += it.first }
            // Apps often carry the same sentence in several slight variations. One of each will do.
            val openings = HashSet<String>()
            picks.filter { taken.add(it) && openings.add(it.take(28).lowercase()) }.forEach { out += TrayLine(a.app, a.label, it) }
        }
        return out
    }

    /** A new order every day, with the stronger lines still likely to come early. */
    private fun arrange(lines: List<TrayLine>): List<TrayLine> {
        val dice = Random(LocalDate.now().toEpochDay())
        return takeTurns(lines.map { it to interest(it.text, 1) + dice.nextInt(16) }.sortedByDescending { it.second }.map { it.first })
    }

    /** Lets the kinds take turns, because ten warnings about deleted data in a row stop being frightening. */
    private fun takeTurns(lines: List<TrayLine>): List<TrayLine> {
        val kinds = listOf(Drawer.FINAL, Drawer.STAFF, Drawer.SORRY, Drawer.TROUBLE, Drawer.ALL)
        val piles = lines.groupBy { line -> kinds.first { it.holds(line.text) } }.values.map { ArrayDeque(it) }
        return buildList { while (size < lines.size) for (pile in piles) pile.removeFirstOrNull()?.let(::add) }
    }

    /** One app's whole tray, strongest lines first. Variations on a line already set come after the rest. */
    suspend fun tray(app: String): List<TrayLine> = withContext(Dispatchers.IO) {
        val g = loadGalley(galley(app)) ?: return@withContext emptyList()
        val ranked = g.lines.map { TrayLine(app, g.label, it.text) to interest(it.text, 1) }.sortedByDescending { it.second }.map { it.first }
        val openings = HashSet<String>()
        val (fresh, repeats) = ranked.partition { openings.add(it.opening()) }
        takeTurns(fresh) + repeats
    }

    private fun TrayLine.opening() = text.take(28).lowercase()

    data class Found(val lines: List<TrayLine>, val total: Int, val finished: Boolean)

    fun search(query: String): Flow<Found> = flow {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val hits = ArrayList<TrayLine>()
        val had = HashSet<String>()
        var total = 0
        if (words.isNotEmpty()) for (a in _state.value.apps) {
            if (a.lines == 0) continue
            val before = total
            loadGalley(galley(a.app))?.lines?.forEach { line ->
                if (words.all { line.text.contains(it, ignoreCase = true) } && had.add(line.text)) {
                    total++
                    if (hits.size < MOST_HITS) hits += TrayLine(a.app, a.label, line.text)
                }
            }
            if (total != before) emit(Found(hits.toList(), total, false))
        }
        emit(Found(hits.toList(), total, true))
    }.flowOn(Dispatchers.IO)

    suspend fun setKept(change: (List<Kept>) -> List<Kept>) = keeping.withLock {
        withContext(Dispatchers.IO) {
            val next = change(_state.value.kept)
            try {
                saveKept(keptFile, next)
                _state.update { it.copy(kept = next) }
            } catch (e: IOException) {
                Log.w(TAG, "Could not save kept lines", e)
                _state.update { it.copy(problem = true) }
            }
        }
    }

    /** Called when the updates page is left, so the marks stay visible while it is open. */
    fun markSeen() {
        // Counts only what was on the page. A reading still under way may bring more a moment later.
        val seen = _state.value.proofs.maxOfOrNull { it.at } ?: return
        prefs.edit { putLong("seen", seen) }
        _state.update { it.copy(seenAt = seen) }
    }

    var opened: Boolean
        get() = prefs.getBoolean("opened", false)
        set(v) = prefs.edit { putBoolean("opened", v) }
    var tellMe: Boolean
        get() = prefs.getBoolean("tell", false)
        set(v) = prefs.edit { putBoolean("tell", v) }
    var ticks: Boolean
        get() = prefs.getBoolean("ticks", true)
        set(v) = prefs.edit { putBoolean("ticks", v) }

    private fun galley(app: String) = File(galleys, app)

    /** Themes and vendor tweaks are installed like apps, but only override another app's looks. */
    private fun PackageInfo.isApp() = applicationInfo?.let { "/overlay/" !in it.sourceDir.orEmpty() && "/resource-cache/" !in it.sourceDir.orEmpty() } ?: false

    private fun PackageInfo.build() = "${PackageInfoCompat.getLongVersionCode(this)}:$lastUpdateTime" +
        if (packageName == "android") ":${Build.FINGERPRINT}" else ""

    private fun ApplicationInfo.name(app: String): String =
        if (app == "android") context.getString(R.string.android_itself)
        else loadLabel(context.packageManager).toString().replace(Regex("\\s+"), " ").trim().ifEmpty { app }

    private fun ApplicationInfo.files(): List<File> =
        (listOfNotNull(publicSourceDir ?: sourceDir) + splitPublicSourceDirs.orEmpty().filterNotNull()).map(::File).filter { it.canRead() }

    private companion object {
        const val TAG = "Overset"
        const val PER_APP = 40
        const val PER_DRAWER = 25
        const val MOST_HITS = 300
    }
}
