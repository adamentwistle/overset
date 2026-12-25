package overset.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Everything kept about one app: which build was read and the sentences found in it. */
data class Galley(
    val app: String,
    val label: String,
    val version: String,
    /** Changes whenever the installed build changes. */
    val build: String,
    /** The languages the sentences were read in. */
    val languages: String,
    val lines: List<Line>,
)

/** One update of one app, with what it did to the sentences. */
data class Proof(
    val app: String,
    val label: String,
    val from: String,
    val to: String,
    val at: Long,
    val revision: Revision,
)

data class Kept(val app: String, val label: String, val text: String, val at: Long)

private const val GALLEY = 0x0E5E7001
private const val PROOF = 0x0E5E7002
private const val KEPT = 0x0E5E7003

private fun DataOutputStream.text(s: String) {
    val bytes = s.toByteArray()
    writeInt(bytes.size)
    write(bytes)
}

private fun DataInputStream.text(): String {
    val size = readInt()
    if (size !in 0..1_000_000) throw IOException("Damaged file")
    return String(ByteArray(size).also(::readFully))
}

private fun DataInputStream.count(): Int = readInt().also { if (it !in 0..5_000_000) throw IOException("Damaged file") }

/** Writes beside the target first, so a crash or a full disk never leaves half a file behind. */
private fun save(file: File, kind: Int, body: DataOutputStream.() -> Unit) {
    file.parentFile?.mkdirs()
    val draft = File(file.path + ".new")
    try {
        DataOutputStream(GZIPOutputStream(draft.outputStream(), 1 shl 15)).use { it.writeInt(kind); it.body() }
        if (!draft.renameTo(file)) throw IOException("Could not save ${file.name}")
    } finally {
        draft.delete()
    }
}

/** Null when the file is missing or damaged. Callers then read the app afresh. */
private fun <T> load(file: File, kind: Int, body: DataInputStream.() -> T): T? = try {
    if (!file.exists()) null
    else DataInputStream(GZIPInputStream(file.inputStream(), 1 shl 15).buffered(1 shl 15)).use {
        if (it.readInt() != kind) return@use null
        // Reading to the very end makes the checksum count, so a flipped bit is noticed.
        it.body().takeIf { _ -> it.read() == -1 }
    }
} catch (_: IOException) {
    null
}

private fun DataOutputStream.lines(lines: List<Line>) {
    writeInt(lines.size)
    lines.forEach { text(it.key); text(it.text) }
}

private fun DataInputStream.lines(): List<Line> = List(count()) { Line(text(), text()) }

fun Galley.save(file: File) = save(file, GALLEY) {
    text(app); text(label); text(version); text(build); text(languages); lines(lines)
}

fun loadGalley(file: File): Galley? = load(file, GALLEY) { Galley(text(), text(), text(), text(), text(), lines()) }

fun Proof.save(file: File) = save(file, PROOF) {
    text(app); text(label); text(from); text(to); writeLong(at)
    lines(revision.added)
    writeInt(revision.changed.size)
    revision.changed.forEach { text(it.key); text(it.before); text(it.after) }
    lines(revision.removed)
}

fun loadProof(file: File): Proof? = load(file, PROOF) {
    Proof(text(), text(), text(), text(), readLong(), Revision(lines(), List(count()) { Change(text(), text(), text()) }, lines()))
}

fun saveKept(file: File, kept: List<Kept>) = save(file, KEPT) {
    writeInt(kept.size)
    kept.forEach { text(it.app); text(it.label); text(it.text); writeLong(it.at) }
}

fun loadKept(file: File): List<Kept> = load(file, KEPT) { List(count()) { Kept(text(), text(), text(), readLong()) } }.orEmpty()

/** Which sentences turn up in three or more apps, counted by hash to stay small. */
class SharedLines {
    private val seen = HashMap<Int, Byte>()

    fun add(lines: List<Line>) {
        for (line in lines) {
            val h = line.text.hashCode()
            val n = seen[h] ?: 0
            if (n < 3) seen[h] = (n + 1).toByte()
        }
    }

    fun appsSharing(text: String): Int = seen[text.hashCode()]?.toInt() ?: 0
}

private const val ROWS = 0x0E5E7004

/** Small tables of text: the index of apps and the front tray. */
fun saveRows(file: File, rows: List<List<String>>) = save(file, ROWS) {
    writeInt(rows.size)
    rows.forEach { row -> writeInt(row.size); row.forEach { text(it) } }
}

fun loadRows(file: File): List<List<String>>? = load(file, ROWS) { List(count()) { List(count()) { text() } } }
