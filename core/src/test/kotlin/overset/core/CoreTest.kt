package overset.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class Out { val b = ByteArrayOutputStream()
    fun u8(v: Int) = apply { b.write(v) }
    fun u16(v: Int) = apply { u8(v and 255); u8(v shr 8 and 255) }
    fun i32(v: Int) = apply { u16(v and 0xffff); u16(v ushr 16) }
    fun raw(v: ByteArray) = apply { b.write(v) }
    fun bytes(): ByteArray = b.toByteArray() }

private fun pool(utf8: Boolean, vararg s: String): ByteArray {
    val data = Out(); val offs = ArrayList<Int>()
    for (t in s) { offs += data.bytes().size
        if (utf8) { val e = t.toByteArray(); fun len(n: Int) { if (n > 127) data.u8(n shr 8 or 128); data.u8(n and 255) }
            len(t.length); len(e.size); data.raw(e).u8(0) }
        else { data.u16(t.length); t.forEach { data.u16(it.code) }; data.u16(0) } }
    while (data.bytes().size % 4 != 0) data.u8(0)
    val head = 28 + s.size * 4
    return Out().u16(1).u16(28).i32(head + data.bytes().size).i32(s.size).i32(0).i32(if (utf8) 256 else 0).i32(head).i32(0)
        .apply { offs.forEach { i32(it) } }.raw(data.bytes()).bytes()
}

private enum class Shape { PLAIN, SPARSE, OFFSET16, COMPACT }

private fun type(lang: String, night: Int, shape: Shape, entries: List<Pair<Int, Int>>): ByteArray {
    val body = Out(); val offs = ArrayList<Int>()
    for ((key, value) in entries) { offs += body.bytes().size
        if (shape == Shape.COMPACT) body.u16(key).u16(0x0308).i32(value) else body.u16(8).u16(0).i32(key).u16(8).u8(0).u8(3).i32(value) }
    val table = Out()
    offs.forEachIndexed { i, o -> when (shape) { Shape.SPARSE -> table.u16(i).u16(o / 4); Shape.OFFSET16 -> table.u16(o / 4); else -> table.i32(o) } }
    if (table.bytes().size % 4 != 0) table.u16(0xffff)
    val config = ByteArray(64); ByteBuffer.wrap(config).order(ByteOrder.LITTLE_ENDIAN).putInt(64)
    lang.forEachIndexed { i, c -> config[8 + i] = c.code.toByte() }; config[29] = night.toByte()
    val start = 20 + 64 + table.bytes().size
    return Out().u16(0x201).u16(84).i32(start + body.bytes().size).u8(1).u8(when (shape) { Shape.SPARSE -> 1; Shape.OFFSET16 -> 2; else -> 0 }).u16(0)
        .i32(entries.size).i32(start).raw(config).raw(table.bytes()).raw(body.bytes()).bytes()
}

private fun table(values: ByteArray, keys: ByteArray, vararg types: ByteArray): ByteArray {
    val names = pool(true, "string")
    val body = types.fold(ByteArray(0)) { a, t -> a + t }
    val size = 288 + names.size + keys.size + body.size
    val pkg = Out().u16(0x200).u16(288).i32(size).i32(0x7f).raw(ByteArray(256)).i32(288).i32(0).i32(288 + names.size).i32(0).i32(0).raw(names).raw(keys).raw(body).bytes()
    return Out().u16(2).u16(12).i32(12 + values.size + pkg.size).i32(1).raw(values).raw(pkg).bytes()
}

private fun read(b: ByteArray, vararg langs: String) = ResourceTable(ByteBuffer.wrap(b), langs.toList()).strings()

class CoreTest {
    private val keys = pool(true, "bye", "hi")

    @Test fun readsEveryStorageShapeInBothEncodings() {
        for (utf8 in listOf(true, false)) for (shape in Shape.entries) {
            val long = "ü".repeat(150)
            val t = table(pool(utf8, "Good bye now", long), keys, type("", 0, shape, listOf(0 to 0, 1 to 1)))
            assertEquals(listOf("bye" to "Good bye now", "hi" to long), read(t, "en-US").map { it.name to it.text }, "$shape utf8=$utf8")
        }
    }

    @Test fun prefersTheReadersLanguageAndFallsBackToTheDefault() {
        val t = table(pool(true, "Default", "Deutsch", "Französisch"), keys,
            type("", 0, Shape.PLAIN, listOf(0 to 0, 1 to 0)), type("de", 0, Shape.PLAIN, listOf(0 to 1)), type("fr", 0, Shape.PLAIN, listOf(0 to 2)))
        assertEquals(listOf("Deutsch", "Default"), read(t, "de-DE").map { it.text })
        assertEquals(listOf("Default", "Default"), read(t, "es-ES").map { it.text })
        assertEquals(listOf("Französisch", "Default"), read(t, "fr-CA", "de-DE").map { it.text })
    }

    @Test fun ignoresEntriesForSpecialScreens() {
        val t = table(pool(true, "Normal", "Night"), keys, type("", 0x20, Shape.PLAIN, listOf(0 to 1, 1 to 1)), type("", 0, Shape.PLAIN, listOf(0 to 0)))
        assertEquals(listOf("Normal"), read(t, "en-US").map { it.text })
    }

    @Test fun damagedTablesFailCleanly() {
        val good = table(pool(true, "Good bye now", "Hello"), keys, type("", 0, Shape.PLAIN, listOf(0 to 0, 1 to 1)))
        assertFailsWith<BadTable> { read(ByteArray(0)) }
        assertFailsWith<BadTable> { read(ByteArray(64)) }
        val r = Random(7)
        repeat(20_000) {
            val bad = good.copyOf(if (it % 3 == 0) r.nextInt(good.size) else good.size)
            if (bad.isNotEmpty()) repeat(1 + r.nextInt(4)) { bad[r.nextInt(bad.size)] = r.nextInt().toByte() }
            try { read(bad, "en-US") } catch (_: BadTable) { }
        }
    }

    @Test fun keepsSentencesAndDropsCode() {
        assertEquals("$BLANK has left the chat", readable("%1\$s has left the <b>chat</b>"))
        assertEquals("Tom & Jerry fight again", readable("Tom &amp; Jerry   fight\nagain"))
        assertEquals("Battery at 100% right now", readable("Battery at 100%% right now"))
        assertEquals("削除しますか。元に戻せません", readable("削除しますか。元に戻せません"))
        listOf("OK", "", "https://example.com/a b c", "com.example.some.Class", "M12 4 L 5 6 z 8 9", "a_b c_d e_f", "SELECT * FROM x;", "x".repeat(2000)).forEach { assertNull(readable(it), it) }
    }

    @Test fun removesRepeatsAndSurvivesHiddenNames() {
        val raw = listOf("One fine day", "Two fine days", "One fine day").mapIndexed { i, t -> RawString(i, "hidden", t) }
        assertEquals(listOf(Line("One fine day", "One fine day"), Line("Two fine days", "Two fine days")), linesOf(raw))
    }

    @Test fun findsWhatAnUpdateChanged() {
        val old = listOf(Line("a", "Please look at your device"), Line("b", "You can go now"), Line("c", "Same old words"), Line("d", "Reused name here"))
        val new = listOf(Line("a", "Look at your camera"), Line("e", "Something brand new"), Line("z", "Same old words"), Line("d", "Totally unrelated sentence arrives"))
        val r = revise(old, new)
        assertEquals(setOf("e", "d"), r.added.map { it.key }.toSet())
        assertEquals(listOf(Change("a", "Please look at your device", "Look at your camera")), r.changed)
        assertEquals(setOf("b", "d"), r.removed.map { it.key }.toSet())
        assertTrue(revise(listOf(Line("a", "Exit Scroll Mode un successful.")), listOf(Line("a", "Exit scroll mode unsuccessful"))).isEmpty)
        assertTrue(revise(old, old.reversed()).isEmpty)
        assertEquals(new.toSet(), revise(emptyList(), new).added.toSet())
    }

    @Test fun saysOnlyWhatTheWordsShow() {
        assertEquals(listOf(Sense.CHOICE), sensesOf("You can turn this off at any time."))
        assertEquals(listOf(Sense.PRIVACY), sensesOf("We may share your location with delivery partners."))
        assertEquals(listOf(Sense.FINAL, Sense.MONEY, Sense.QUESTION, Sense.BLANKS), sensesOf("Your subscription to $BLANK will be deleted. Go on?"))
        assertEquals(listOf(Sense.LABEL), sensesOf("Show more options"))
        assertEquals(listOf(Sense.PLAIN), sensesOf("Your parcel was opened by customs."))
        // A battery is charged without anybody paying.
        assertEquals(listOf(Sense.PLAIN), sensesOf("Your battery is fully charged now."))
    }

    @Test fun namesWhatARewordingDid() {
        assertEquals(Shift("30" to "14", emptyList(), emptyList()), shiftOf("Free returns for 30 days.", "Free returns for 14 days."))
        assertEquals(Shift(null, emptyList(), listOf(Sense.SORRY)), shiftOf("Sorry, we could not find it.", "We could not find it."))
        assertEquals(Shift(null, listOf(Sense.MONEY), emptyList()), shiftOf("Keep your storage", "Keep your storage for a monthly fee"))
        assertEquals("1,000" to "2,500.50", shiftOf("Up to 1,000.", "Up to 2,500.50.").number)
        assertTrue(shiftOf("Pick 1 of 2 now", "Choose 3 of 4 now").isEmpty)
    }

    @Test fun putsWeightyChangesFirst() {
        val r = revise(emptyList(), listOf(Line("a", "Sorry, that failed permanently for you."), Line("b", "A fee applies here")))
        assertEquals(listOf("b", "a"), r.added.map { it.key })
        assertEquals(r, r.ranked())
    }

    @Test fun marksUpWordByWord() {
        assertEquals(listOf(Piece(Mark.KEPT, "Allows the app to"), Piece(Mark.CUT, "access"), Piece(Mark.SET, "track your"), Piece(Mark.KEPT, "head")),
            markUp("Allows the app to access head", "Allows the app to track your head"))
        val r = Random(3); fun s() = List(1 + r.nextInt(9)) { "abcd"[r.nextInt(4)].toString() }.joinToString(" ")
        repeat(2000) { val a = s(); val b = s(); val m = markUp(a, b)
            assertEquals(b, m.filter { it.mark != Mark.CUT }.joinToString(" ") { it.text })
            assertEquals(a, m.filter { it.mark != Mark.SET }.joinToString(" ") { it.text }) }
    }

    @Test fun sortsIntoDrawers() {
        assertTrue(Drawer.FINAL.holds("This can’t be undone."))
        assertTrue(Drawer.SORRY.holds("Oops, that’s on us"))
        assertTrue(Drawer.STAFF.holds("For testing only"))
        assertTrue(!Drawer.TROUBLE.holds("Everything is fine"))
        assertTrue(Drawer.STAFF.holds("TODO: write this"))
        assertTrue(Drawer.STAFF.holds("To-do: ask legal"))
        assertTrue(!Drawer.STAFF.holds("Nothing to do: relax"))
        assertTrue(!Drawer.FINAL.holds("This will be"))
        assertEquals(listOf(null, null, null, "Line one line two"), listOf("See https://example.com for more", "PLEASE_USE THE OTHER_ONE", "set the my_name value here", " Line  one\nline\ttwo ").map(::readable))
        assertEquals(0, interest("Navigate up from here", 3))
        assertTrue(interest("All your photos will be deleted forever.", 1) > interest("Swipe left to see more", 1))
        assertTrue(interest("Checking your phone", 1) > interest("track where you are looking", 1))
    }

    private fun temp(name: String) = java.io.File.createTempFile(name, ".bin").also { it.deleteOnExit() }

    @Test fun readsTheTableFromAnAppFileEitherWayItIsPacked() {
        val t = table(pool(true, "Good bye now", "Hello out there"), keys, type("", 0, Shape.PLAIN, listOf(0 to 0, 1 to 1)))
        for (stored in listOf(true, false)) {
            val f = temp("apk")
            java.util.zip.ZipOutputStream(f.outputStream()).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("classes.dex")); z.write(ByteArray(999)); z.closeEntry()
                val e = java.util.zip.ZipEntry("resources.arsc")
                if (stored) { e.method = java.util.zip.ZipEntry.STORED; e.size = t.size.toLong(); e.crc = java.util.zip.CRC32().apply { update(t) }.value }
                z.putNextEntry(e); z.write(t); z.closeEntry()
            }
            assertEquals(listOf("Good bye now", "Hello out there"), readApp(listOf(f), listOf("en-US")).map { it.text })
            assertEquals(stored, resourceTableIn(f)!!.isDirect)
        }
        val none = temp("none")
        java.util.zip.ZipOutputStream(none.outputStream()).use { it.putNextEntry(java.util.zip.ZipEntry("a")); it.closeEntry() }
        assertEquals(emptyList(), readApp(listOf(none), listOf("en-US")))
    }

    @Test fun languagePartsReplaceTheBaseText() {
        fun apk(t: ByteArray) = temp("part").also { f -> java.util.zip.ZipOutputStream(f.outputStream()).use { it.putNextEntry(java.util.zip.ZipEntry("resources.arsc")); it.write(t); it.closeEntry() } }
        val base = apk(table(pool(true, "Good bye now", "Only in base here"), keys, type("", 0, Shape.PLAIN, listOf(0 to 0, 1 to 1))))
        val german = apk(table(pool(true, "Auf Wiedersehen bis dann"), keys, type("de", 0, Shape.PLAIN, listOf(0 to 0))))
        assertEquals(listOf("Auf Wiedersehen bis dann", "Only in base here"), readApp(listOf(base, german), listOf("de-DE")).map { it.text })
        assertEquals(listOf("Good bye now", "Only in base here"), readApp(listOf(base, german), listOf("en-US")).map { it.text })
    }

    @Test fun savedFilesComeBackWholeAndDamagedOnesAreRefused() {
        val f = temp("galley")
        val g = Galley("a.b", "Äpp", "1.0", "b1", "en-US", List(500) { Line("k$it", "Line number $it 🙂 $BLANK") })
        g.save(f); assertEquals(g, loadGalley(f))
        val p = Proof("a.b", "Äpp", "1.0", "2.0", 42, Revision(g.lines, listOf(Change("k", "x", "y")), g.lines.take(3)))
        val pf = temp("proof"); p.save(pf); assertEquals(p, loadProof(pf))
        assertNull(loadGalley(pf))
        val bytes = f.readBytes()
        val r = Random(5)
        repeat(300) { f.writeBytes(bytes.copyOf(r.nextInt(bytes.size))); assertNull(loadGalley(f)) }
        repeat(300) { f.writeBytes(bytes.copyOf().also { b -> b[20 + r.nextInt(b.size - 20)] = r.nextInt().toByte() }); loadGalley(f).let { assertTrue(it == null || it == g) } }
        assertNull(loadGalley(java.io.File("/nowhere/at/all")))
        val k = listOf(Kept("a", "b", "c", 9)); saveKept(f, k); assertEquals(k, loadKept(f))
    }

    @Test fun countsSharedLines() {
        val s = SharedLines(); repeat(5) { s.add(listOf(Line("a", "Navigate up"))) }; s.add(listOf(Line("a", "Mine alone")))
        assertEquals(3, s.appsSharing("Navigate up")); assertEquals(1, s.appsSharing("Mine alone")); assertEquals(0, s.appsSharing("Other"))
    }
}
