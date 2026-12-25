package overset.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.ZipFile

private const val TABLE_NAME = "resources.arsc"
private const val LARGEST_TABLE = 96L * 1024 * 1024

/**
 * Finds the resource table inside an app file. Modern apps store it uncompressed, so it can be
 * mapped straight from storage instead of being copied into memory.
 */
fun resourceTableIn(apk: File): ByteBuffer? {
    RandomAccessFile(apk, "r").use { file ->
        val at = storedTable(file)
        if (at != null) return file.channel.map(FileChannel.MapMode.READ_ONLY, at.first, at.second)
    }
    ZipFile(apk).use { zip ->
        val entry = zip.getEntry(TABLE_NAME) ?: return null
        if (entry.size > LARGEST_TABLE) return null
        return ByteBuffer.wrap(zip.getInputStream(entry).use { it.readBytes() })
    }
}

/** Offset and length of an uncompressed table, or null when it is missing or compressed. */
private fun storedTable(file: RandomAccessFile): Pair<Long, Long>? {
    val length = file.length()
    val tailSize = minOf(length, 65_557L).toInt()
    if (tailSize < 22) return null
    val tail = file.read(length - tailSize, tailSize)
    val end = (tailSize - 22 downTo 0).firstOrNull { tail.getInt(it) == 0x06054b50 } ?: return null
    val size = tail.getInt(end + 12)
    val start = tail.getInt(end + 16).toUInt().toLong()
    if (size <= 0 || start + size > length) return null
    val directory = file.read(start, size)
    var at = 0
    while (at + 46 <= size && directory.getInt(at) == 0x02014b50) {
        val nameLength = directory.getShort(at + 28).toInt() and 0xffff
        val extra = (directory.getShort(at + 30).toInt() and 0xffff) + (directory.getShort(at + 32).toInt() and 0xffff)
        if (nameLength == TABLE_NAME.length && at + 46 + nameLength <= size &&
            TABLE_NAME.indices.all { directory.get(at + 46 + it) == TABLE_NAME[it].code.toByte() }
        ) {
            if (directory.getShort(at + 10).toInt() != 0) return null
            val bytes = directory.getInt(at + 24).toUInt().toLong()
            val header = directory.getInt(at + 42).toUInt().toLong()
            if (header + 30 > length) return null
            val local = file.read(header, 30)
            val data = header + 30 + (local.getShort(26).toInt() and 0xffff) + (local.getShort(28).toInt() and 0xffff)
            return if (data + bytes <= length) data to bytes else null
        }
        at += 46 + nameLength + extra
    }
    return null
}

private fun RandomAccessFile.read(at: Long, size: Int): ByteBuffer {
    val bytes = ByteArray(size)
    seek(at)
    readFully(bytes)
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
}

/** All sentences of one installed app. Its text may be spread over a base file and language parts. */
fun readApp(files: List<File>, languages: List<String>): List<Line> {
    val merged = LinkedHashMap<Int, RawString>()
    for (file in files) {
        val table = resourceTableIn(file) ?: continue
        // Language parts come after the base file and hold the better match, so they win.
        for (s in ResourceTable(table, languages).strings()) merged[s.id] = s
    }
    return linesOf(merged.values.toList())
}
