package overset.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One string resource as it is stored in an app: its resource name and its raw text. */
data class RawString(val id: Int, val name: String, val text: String)

class BadTable(message: String) : Exception(message)

/**
 * Reads the string and plural resources out of a compiled Android resource table (resources.arsc).
 *
 * Android's own Resources class can only answer for one id at a time and hides which language an
 * answer came from. This reader walks the table once and picks, for each resource, the best match
 * for the reader's languages, ignoring entries meant for special screens, watches or cars.
 */
class ResourceTable(source: ByteBuffer, private val languages: List<String>) {
    private val buf: ByteBuffer = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    private val best = HashMap<Int, Candidate>()

    private class Candidate(val score: Int, val name: String, val text: String)

    fun strings(): List<RawString> {
        best.clear()
        try {
            readTable()
        } catch (e: IndexOutOfBoundsException) {
            throw BadTable("The table ends too early (${buf.limit()} bytes)")
        } catch (e: IllegalArgumentException) {
            throw BadTable("The table points outside itself (${buf.limit()} bytes)")
        }
        return best.entries.sortedBy { it.key.toUInt() }.map { RawString(it.key, it.value.name, it.value.text) }
    }

    private fun u8(at: Int) = buf.get(at).toInt() and 0xff
    private fun u16(at: Int) = buf.getShort(at).toInt() and 0xffff
    private fun i32(at: Int) = buf.getInt(at)

    private fun readTable() {
        if (buf.limit() < 12 || u16(0) != TABLE) throw BadTable("Not a resource table")
        var at = u16(2)
        var values: StringPool? = null
        while (at + 8 <= buf.limit()) {
            val size = chunkSize(at)
            when (u16(at)) {
                POOL -> if (values == null) values = StringPool(at)
                PACKAGE -> readPackage(at, size, values ?: throw BadTable("A package came before its text"))
            }
            at += size
        }
    }

    private fun chunkSize(at: Int): Int {
        val size = i32(at + 4)
        if (size < 8 || size > buf.limit() - at) throw BadTable("Bad block size $size at byte $at")
        return size
    }

    private fun readPackage(start: Int, size: Int, values: StringPool) {
        val packageId = i32(start + 8)
        val types = StringPool(start + i32(start + 268))
        val keys = StringPool(start + i32(start + 276))
        var at = start + u16(start + 2)
        val end = start + size
        while (at + 8 <= end) {
            val chunk = chunkSize(at)
            if (u16(at) == TYPE) {
                val typeId = u8(at + 8)
                val typeName = types[typeId - 1]
                if (typeName == "string" || typeName == "plurals") {
                    val score = score(at + 20)
                    if (score > 0) readType(at, (packageId shl 24) or (typeId shl 16), score, keys, values)
                }
            }
            at += chunk
        }
    }

    /** 0 means "not for this reader". A plain default entry scores 1, a language match scores more. */
    private fun score(config: Int): Int {
        val size = i32(config)
        // Everything except the locale must be unset: no car, watch, night, carrier or size variants.
        for (i in 4 until minOf(size, 64)) {
            val isLocale = i in 8..11 || i in 36..47
            // Byte 24..25 is the SDK version, which only says how new the phone must be.
            if (!isLocale && i !in 24..27 && u8(config + i) != 0) return 0
        }
        val a = u8(config + 8)
        val b = u8(config + 9)
        if (a == 0) return 1
        val language = if (a and 0x80 != 0) {
            // Three letter codes are packed five bits at a time.
            val packed = (a shl 8) or b
            charArrayOf(
                'a' + (packed and 0x1f), 'a' + ((packed shr 5) and 0x1f), 'a' + ((packed shr 10) and 0x1f),
            ).concatToString()
        } else "${a.toChar()}${b.toChar()}"
        val region = if (u8(config + 10) == 0) "" else "${u8(config + 10).toChar()}${u8(config + 11).toChar()}"
        val tag = if (region.isEmpty()) language else "$language-$region"
        languages.forEachIndexed { i, wanted ->
            val base = (languages.size - i) * 10
            if (tag == wanted) return base + 3
            if (region.isEmpty() && language == wanted.substringBefore('-')) return base + 2
        }
        return 0
    }

    private fun readType(start: Int, idBase: Int, score: Int, keys: StringPool, values: StringPool) {
        val flags = u8(start + 9)
        val count = i32(start + 12)
        val entries = start + i32(start + 16)
        val offsets = start + u16(start + 2)
        for (i in 0 until count) {
            val index: Int
            val offset: Int
            if (flags and SPARSE != 0) {
                index = u16(offsets + i * 4)
                offset = u16(offsets + i * 4 + 2) * 4
            } else if (flags and OFFSET16 != 0) {
                index = i
                val raw = u16(offsets + i * 2)
                if (raw == 0xffff) continue
                offset = raw * 4
            } else {
                index = i
                offset = i32(offsets + i * 4)
                if (offset == -1) continue
            }
            val id = idBase or index
            val known = best[id]
            if (known != null && known.score >= score) continue
            readEntry(entries + offset, keys, values)?.let { (name, text) -> best[id] = Candidate(score, name, text) }
        }
    }

    private fun readEntry(at: Int, keys: StringPool, values: StringPool): Pair<String, String>? {
        val flags = u16(at + 2)
        if (flags and COMPACT != 0) {
            if (flags shr 8 != STRING_VALUE) return null
            return keys[u16(at)] to values[i32(at + 4)]
        }
        val name = keys[i32(at + 4)]
        if (flags and COMPLEX == 0) {
            val value = at + u16(at)
            return if (u8(value + 3) == STRING_VALUE) name to values[i32(value + 4)] else null
        }
        // Plurals: keep the "other" form, which every language has, or else the first text there is.
        var chosen: String? = null
        val pairs = at + u16(at)
        for (i in 0 until i32(at + 12)) {
            val pair = pairs + i * 12
            if (u8(pair + 4 + 3) != STRING_VALUE) continue
            val isOther = i32(pair) == PLURAL_OTHER
            if (chosen == null || isOther) chosen = values[i32(pair + 8)]
        }
        return chosen?.let { name to it }
    }

    private inner class StringPool(private val start: Int) {
        private val count = i32(start + 8)
        private val utf8 = i32(start + 16) and 0x100 != 0
        private val strings = start + i32(start + 20)
        private val offsets = start + u16(start + 2)

        operator fun get(index: Int): String {
            if (index < 0 || index >= count) return ""
            var at = strings + i32(offsets + index * 4)
            if (utf8) {
                at += if (u8(at) and 0x80 != 0) 2 else 1
                val length = if (u8(at) and 0x80 != 0) ((u8(at) and 0x7f) shl 8 or u8(at + 1)).also { at += 2 }
                else u8(at).also { at += 1 }
                return String(ByteArray(length) { buf.get(at + it) }, Charsets.UTF_8)
            }
            val length = if (u16(at) and 0x8000 != 0) ((u16(at) and 0x7fff) shl 16 or u16(at + 2)).also { at += 4 }
            else u16(at).also { at += 2 }
            if (length > (buf.limit() - at) / 2) throw BadTable("A sentence runs past the end of the table")
            return String(CharArray(length) { buf.getChar(at + it * 2) })
        }
    }

    private companion object {
        const val POOL = 0x0001
        const val TABLE = 0x0002
        const val PACKAGE = 0x0200
        const val TYPE = 0x0201
        const val SPARSE = 0x01
        const val OFFSET16 = 0x02
        const val COMPLEX = 0x0001
        const val COMPACT = 0x0008
        const val STRING_VALUE = 0x03
        const val PLURAL_OTHER = 0x01000004
    }
}
