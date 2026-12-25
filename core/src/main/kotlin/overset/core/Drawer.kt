package overset.core

/** The drawers sentences are sorted into. The rules read English; other languages still get [ALL]. */
enum class Drawer(vararg phrases: String) {
    ALL,
    TROUBLE("can't", "cant", "cannot", "couldn't", "couldnt", "failed", "unable", "error", "problem", "went wrong", "not available", "denied", "expired", "blocked"),
    FINAL(
        "permanently", "forever", "erase all", "no way back", "last chance",
        "can't be undone", "can't be recovered", "can't be restored", "cannot be undone", "cannot be recovered", "cannot be restored",
        "will be deleted", "will be erased", "will be lost", "will be removed",
    ),
    SORRY("sorry", "apologise", "apologize", "oops", "whoops", "uh oh", "our fault", "our bad", "bear with us"),
    STAFF(
        "debug", "dogfood", "internal use", "internal only", "internal build", "test only", "testing only", "for testing", "developer only", "developers only",
        "do not translate", "not implemented", "todo:", "to-do:", "placeholder", "lorem ipsum", "experimental", "employee", "employees",
    );

    internal val phrases = phrases.map { it.split(' ') }

    internal val bit = 1 shl ordinal

    fun holds(text: String) = this == ALL || kindsOf(text) and bit != 0
}

private const val SPEAKS_TO_YOU = 1 shl 10

/** What an update may touch that people would want to know about. Found the same way as the drawers. */
internal enum class Topic(vararg phrases: String) {
    MONEY(
        "price", "prices", "pricing", "subscription", "subscriptions", "free trial", "will be charged", "you'll be charged", "charged to", "payment", "payments",
        "refund", "refunds", "refunded", "free returns", "billing", "billed", "fee", "fees", "purchase", "purchases", "auto renew", "per month", "per year", "discount", "invoice", "costs extra",
    ),
    PRIVACY(
        "privacy", "personal data", "personal information", "personal details", "your data", "your location", "your contacts", "access your camera", "access your microphone",
        "your activity", "your browsing", "browsing history", "third party", "third parties", "advertisers", "personalised ads", "personalized ads",
    ),
    CHOICE(
        "turn off", "turn this off", "turn it off", "turn them off", "turned off", "switch off", "opt out", "opted out", "unsubscribe",
        "cancel anytime", "cancel any time", "cancel at any time", "cancel your subscription", "cancel subscription",
    );

    val phrases = phrases.map { it.split(' ') }
    val bit = 1 shl (11 + ordinal)
}

/** Every phrase by its first word, with the drawer or topic it belongs to. */
private val byFirstWord: Map<String, List<Pair<Int, List<String>>>> =
    (Drawer.entries.flatMap { d -> d.phrases.map { d.bit to it } } + Topic.entries.flatMap { t -> t.phrases.map { t.bit to it } } + listOf("you", "your", "you're", "you've", "you'll", "you'd").map { SPEAKS_TO_YOU to listOf(it) }).groupBy { it.second.first() }

/**
 * Finds all phrases in one walk over the words. Whole phones are sorted with this, and regular
 * expressions made the first reading several times slower.
 */
internal fun kindsOf(text: String): Int {
    val words = ArrayList<String>(24)
    var start = -1
    for (i in 0..text.length) {
        val c = if (i < text.length) text[i] else ' '
        if (c.isLetterOrDigit() || (c == '\'' || c == '’') && start >= 0) {
            if (start < 0) start = i
        } else if (start >= 0) {
            var word = text.substring(start, i).lowercase().replace('’', '\'').trimEnd('\'')
            // "To-do:" is a note to a colleague, "to do" is everyday English.
            if (c == ':' && (word == "todo" || word == "do" && words.lastOrNull() == "to" && text[start - 1] == '-')) word = if (word == "do") "to-do:" else "todo:"
            words += word
            start = -1
        }
    }
    var kinds = 0
    for (i in words.indices) for ((kind, phrase) in byFirstWord[words[i]] ?: continue) {
        if (i + phrase.size <= words.size && phrase.indices.all { words[i + it] == phrase[it] }) kinds = kinds or kind
    }
    return kinds
}

/**
 * How much a sentence deserves to be seen first. Sentences shared by many apps come from common
 * libraries and say nothing about this one, so they sink.
 */
fun interest(text: String, appsSharing: Int): Int {
    if (appsSharing >= 3) return 0
    val kinds = kindsOf(text)
    var score = 10
    if (text.length in 24..110) score += 6 else if (text.length > 240) score -= 6
    if (kinds and Drawer.FINAL.bit != 0) score += 9
    if (kinds and Drawer.STAFF.bit != 0) score += 9
    if (kinds and Drawer.SORRY.bit != 0) score += 7
    if (kinds and Drawer.TROUBLE.bit != 0) score += 3
    if (kinds and SPEAKS_TO_YOU != 0) score += 4
    if (text.last() in ".?!") score += 2
    // "track where you are looking" is the tail of a sentence some other line begins.
    if (text.first().isLowerCase()) score -= 14
    score -= 2 * text.count { it == BLANK }
    return maxOf(1, score)
}
