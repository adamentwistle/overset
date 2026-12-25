package overset.core

/** What a sentence can be seen to be about from its words alone. The first seven come from phrases in English. */
enum class Sense {
    /** Something that will be lost or can't be undone. */
    FINAL,
    MONEY,
    PRIVACY,
    /** Turning something off, opting out, cancelling. */
    CHOICE,
    STAFF,
    SORRY,
    TROUBLE,
    /** Ends in a question mark. */
    QUESTION,
    /** Has a gap the app fills in. */
    BLANKS,
    /** A few words without a full stop, like a button or a title. */
    LABEL,
    PLAIN;

    /** The senses that make a change worth pointing out at the top of an update. */
    val weighty get() = this == MONEY || this == PRIVACY || this == CHOICE

    internal companion object {
        val spoken = mapOf(FINAL to Drawer.FINAL.bit, MONEY to Topic.MONEY.bit, PRIVACY to Topic.PRIVACY.bit, CHOICE to Topic.CHOICE.bit, STAFF to Drawer.STAFF.bit, SORRY to Drawer.SORRY.bit, TROUBLE to Drawer.TROUBLE.bit)
    }
}

private fun spokenSenses(text: String): List<Sense> {
    val kinds = kindsOf(text)
    return Sense.spoken.filterValues { kinds and it != 0 }.keys.toList()
}

/** Never empty. The strongest sense comes first. */
fun sensesOf(text: String): List<Sense> = buildList {
    addAll(spokenSenses(text))
    if (text.last() in "?？؟") add(Sense.QUESTION)
    if (isEmpty()) add(if (text.last().isLetterOrDigit() && text.split(' ').size <= 4) Sense.LABEL else Sense.PLAIN)
    if (BLANK in text) add(Sense.BLANKS)
}

/** What a rewording did that can be told from the words alone. */
data class Shift(val number: Pair<String, String>?, val gained: List<Sense>, val lost: List<Sense>) {
    val isEmpty get() = number == null && gained.isEmpty() && lost.isEmpty()
}

fun shiftOf(before: String, after: String): Shift {
    val a = numbers(before)
    val b = numbers(after)
    val moved = if (a.size == b.size) a.zip(b).filter { it.first != it.second } else emptyList()
    val old = spokenSenses(before)
    val new = spokenSenses(after)
    return Shift(moved.singleOrNull(), new - old.toSet(), old - new.toSet())
}

private fun numbers(text: String): List<String> {
    val out = ArrayList<String>()
    var i = 0
    while (i < text.length) {
        if (!text[i].isDigit()) { i++; continue }
        val start = i
        while (i < text.length && (text[i].isDigit() || text[i] in ".,:" && text.getOrNull(i + 1)?.isDigit() == true)) i++
        out += text.substring(start, i)
    }
    return out
}
