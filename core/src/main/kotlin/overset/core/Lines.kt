package overset.core

/** A sentence an app carries. [text] uses [BLANK] where the app would fill in a name or number. */
data class Line(val key: String, val text: String)

const val BLANK = '\uFFFC'

private val TAG = Regex("<[^>]{1,200}>")
private val PLACEHOLDER = Regex("%(\\d+\\$)?[-#+0,(]*\\d*(\\.\\d+)?[a-zA-Z]|\\{\\{?[^{}]{0,60}\\}?\\}|\\$\\{[^}]{1,60}\\}|\\^\\d")
private val ENTITY = mapOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&nbsp;" to " ")

// Every text on the phone passes through here, so these are plain loops and not regular expressions.

private fun String.isGap(i: Int) = this[i].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' || it == '\u00a0' }

/** One space between words, and none at the ends. */
private fun squeezed(s: String): String {
    val out = StringBuilder(s.length)
    for (i in s.indices) if (!s.isGap(i)) out.append(s[i]) else if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
    return out.toString().trim()
}

private fun Char.isPlain() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_'

/** Links, settings, shapes and shouted constants, which nobody was meant to read. */
private fun looksLikeCode(s: String): Boolean {
    if (s.last() in "{};" || "::" in s || "http://" in s || "https://" in s) return true
    for (i in 1 until s.length - 1) {
        if (s[i] == '_' && s[i - 1] in 'a'..'z' && s[i + 1] in 'a'..'z') return true
        if (s[i] == '=' && s[i - 1].isPlain() && s[i + 1].isPlain()) return true
    }
    return s.all { it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == ' ' } || s.all { it in "MmLlHhVvCcZz ,.-" || it in '0'..'9' }
}

/** Turns a stored string into something a person would read, or null when it is not a sentence. */
fun readable(raw: String): String? {
    if (raw.length < 8 || raw.length > 420) return null
    var s = raw
    if ('<' in s) s = TAG.replace(s, " ")
    if ('&' in s) ENTITY.forEach { (k, v) -> s = s.replace(k, v) }
    // Set the escaped percent signs aside first, or "100%% right" reads as a slot for a value.
    if (s.any { it == '%' || it == '{' || it == '^' }) s = PLACEHOLDER.replace(s.replace("%%", "\uE000"), BLANK.toString()).replace('\uE000', '%')
    s = squeezed(s)
    val words = s.split(' ').count { w -> w.any(Char::isLetter) }
    val spaceless = s.count { it.code in 0x3040..0x30ff || it.code in 0x4e00..0x9fff || it.code in 0x0e00..0x0e7f }
    if (words < 3 && spaceless < 6) return null
    if (looksLikeCode(s)) return null
    if (s.count(Char::isLetter) < s.length / 2) return null
    return s
}

fun linesOf(strings: List<RawString>): List<Line> {
    val seen = HashSet<String>()
    val named = strings.map { it.name }.toHashSet().size > strings.size / 2
    return strings.mapNotNull { s ->
        val text = readable(s.text) ?: return@mapNotNull null
        if (!seen.add(text)) return@mapNotNull null
        // Some apps ship with every resource name replaced by the same word. Their text is its own name.
        Line(if (named) s.name else text, text)
    }
}
