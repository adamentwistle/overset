package overset.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import kotlin.test.Test
import kotlin.test.assertTrue

/** Runs against real Android system tables when their paths are given. */
class RealTableTest {
    private fun load(path: String): List<Line> = RandomAccessFile(File(path), "r").use { f ->
        val t = System.nanoTime()
        val raw = ResourceTable(f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()), listOf("en-US")).strings()
        val lines = linesOf(raw)
        println("$path raw=${raw.size} lines=${lines.size} ms=${(System.nanoTime() - t) / 1_000_000}")
        lines
    }

    @Test fun realTables() {
        val old = System.getProperty("arsc.old").orEmpty().ifEmpty { return }
        val new = System.getProperty("arsc.new")
        val a = load(old); val b = load(new)
        val r = revise(a, b)
        println("added=${r.added.size} changed=${r.changed.size} removed=${r.removed.size}")
        b.shuffled(java.util.Random(4)).take(25).forEach { println("  = ${it.key}: ${it.text}") }
        r.added.shuffled(java.util.Random(4)).take(30).forEach { println("  + ${it.key}: ${it.text}") }
        r.changed.take(15).forEach { println("  ~ " + markUp(it.before, it.after).joinToString(" ") { p -> when (p.mark) { Mark.KEPT -> p.text; Mark.CUT -> "[-${p.text}-]"; Mark.SET -> "{+${p.text}+}" } }) }
        r.removed.take(10).forEach { println("  - ${it.text}") }
        assertTrue(a.size > 500)
    }
}
