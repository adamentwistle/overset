package overset.core

/** What happened between two versions of one app's sentences. */
data class Revision(val added: List<Line>, val changed: List<Change>, val removed: List<Line>) {
    val isEmpty get() = added.isEmpty() && changed.isEmpty() && removed.isEmpty()
    val size get() = added.size + changed.size + removed.size

    /** What people would want to know first comes first: money, privacy, ways out, then the livelier lines. */
    fun ranked(): Revision {
        fun rank(vararg texts: String) = -texts.maxOf { t -> interest(t, 1) + if (sensesOf(t).any { it.weighty }) 40 else 0 }
        return Revision(added.sortedBy { rank(it.text) }, changed.sortedBy { rank(it.before, it.after) }, removed.sortedBy { rank(it.text) })
    }
}

data class Change(val key: String, val before: String, val after: String)

fun revise(old: List<Line>, new: List<Line>): Revision {
    val oldText = old.mapTo(HashSet()) { it.text }
    val newText = new.mapTo(HashSet()) { it.text }
    val oldByKey = old.associateBy { it.key }
    val added = ArrayList<Line>()
    val changed = ArrayList<Change>()
    val replaced = HashSet<String>()
    for (line in new) {
        if (line.text in oldText) continue // Same sentence, perhaps under a new name.
        val before = oldByKey[line.key]
        if (before != null && letters(before.text) == letters(line.text)) { // Only spacing, case or punctuation.
            replaced += before.key
            continue
        }
        if (before != null && before.text !in newText && related(before.text, line.text)) {
            changed += Change(line.key, before.text, line.text)
            replaced += before.key
        } else added += line
    }
    val removed = old.filter { it.text !in newText && it.key !in replaced }
    return Revision(added, changed, removed).ranked()
}

private fun letters(s: String) = s.filter(Char::isLetterOrDigit).lowercase()

/** A reused name with an unrelated sentence is a new sentence, not an edit. */
private fun related(a: String, b: String): Boolean {
    val x = words(a).filter { it.isNotBlank() }.map { it.lowercase() }
    val y = words(b).filter { it.isNotBlank() }.map { it.lowercase() }.toMutableList()
    val shared = x.count { y.remove(it) }
    return shared * 3 >= x.size
}

enum class Mark { KEPT, CUT, SET }

data class Piece(val mark: Mark, val text: String)

private fun words(s: String): List<String> {
    val out = ArrayList<String>()
    var start = 0
    for (i in 1..s.length) {
        if (i == s.length || (s[i] == ' ') != (s[start] == ' ')) {
            out += s.substring(start, i)
            start = i
        }
    }
    return out
}

/** Word by word comparison, for drawing an edit the way a proofreader would mark it. */
fun markUp(before: String, after: String): List<Piece> {
    if (before == after) return if (before.isEmpty()) emptyList() else listOf(Piece(Mark.KEPT, before))
    val a = before.split(' ')
    val b = after.split(' ')
    val lcs = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
        lcs[i][j] = if (a[i] == b[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
    }
    val out = ArrayList<Pair<Mark, MutableList<String>>>()
    fun put(mark: Mark, word: String) {
        if (out.lastOrNull()?.first == mark) out.last().second += word else out += mark to mutableListOf(word)
    }
    var i = 0
    var j = 0
    while (i < a.size || j < b.size) {
        when {
            i < a.size && j < b.size && a[i] == b[j] -> { put(Mark.KEPT, a[i]); i++; j++ }
            i < a.size && (j == b.size || lcs[i + 1][j] >= lcs[i][j + 1]) -> put(Mark.CUT, a[i++])
            else -> put(Mark.SET, b[j++])
        }
    }
    return out.map { (mark, list) -> Piece(mark, list.joinToString(" ")) }
}
