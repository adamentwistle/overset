package app.overset

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import overset.core.Change
import overset.core.Line
import overset.core.Proof
import overset.core.Revision
import overset.core.Sense
import overset.core.sensesOf
import overset.core.shiftOf

private val says = mapOf(
    Sense.FINAL to R.string.says_final, Sense.MONEY to R.string.says_money, Sense.PRIVACY to R.string.says_privacy, Sense.CHOICE to R.string.says_choice,
    Sense.STAFF to R.string.says_staff, Sense.SORRY to R.string.says_sorry, Sense.TROUBLE to R.string.says_trouble,
    Sense.QUESTION to R.string.says_question, Sense.BLANKS to R.string.says_blanks, Sense.LABEL to R.string.says_label, Sense.PLAIN to R.string.says_plain,
)
private val gains = mapOf(
    Sense.FINAL to R.string.gains_final, Sense.MONEY to R.string.gains_money, Sense.PRIVACY to R.string.gains_privacy, Sense.CHOICE to R.string.gains_choice,
    Sense.STAFF to R.string.gains_staff, Sense.SORRY to R.string.gains_sorry, Sense.TROUBLE to R.string.gains_trouble,
)
private val loses = mapOf(
    Sense.FINAL to R.string.loses_final, Sense.MONEY to R.string.loses_money, Sense.PRIVACY to R.string.loses_privacy, Sense.CHOICE to R.string.loses_choice,
    Sense.STAFF to R.string.loses_staff, Sense.SORRY to R.string.loses_sorry, Sense.TROUBLE to R.string.loses_trouble,
)

/** The rules behind most notes read English, so elsewhere a lack of findings means nothing. */
@Composable
private fun readsEnglish() = LocalResources.current.configuration.locales[0].language == "en"

/** One line in plain words, saying only what the sentence itself shows. Null when there is nothing to say. */
@Composable
fun noteOn(text: String): String? {
    val english = readsEnglish()
    val senses = remember(text, english) { sensesOf(text).filter { english || it != Sense.LABEL && it != Sense.PLAIN }.take(2) }
    return senses.map { stringResource(says.getValue(it)) }.joinToString(" ").ifEmpty { null }
}

@Composable
fun noteOn(change: Change): String? {
    val shift = remember(change) { shiftOf(change.before, change.after) }
    if (shift.isEmpty) {
        val about = remember(change) { sensesOf(change.after).firstOrNull { it.weighty } }?.let { stringResource(says.getValue(it)) }
        return listOfNotNull(about, if (readsEnglish()) stringResource(R.string.reworded_only) else null).joinToString(" ").ifEmpty { null }
    }
    val number = shift.number?.let { stringResource(R.string.number_moved, it.first, it.second) }
    val rest = shift.lost.map { stringResource(loses.getValue(it)) } + shift.gained.map { stringResource(gains.getValue(it)) }
    return (listOfNotNull(number) + rest).take(2).joinToString(" ")
}

/** How many of an update's lines touch the things people most want to know about. */
fun weigh(revision: Revision): Map<Sense, Int> {
    val counts = sortedMapOf<Sense, Int>()
    fun count(senses: Set<Sense>) = senses.filter { it.weighty }.forEach { counts.merge(it, 1, Int::plus) }
    (revision.added + revision.removed).forEach { count(sensesOf(it.text).toSet()) }
    revision.changed.forEach { count((sensesOf(it.before) + sensesOf(it.after)).toSet()) }
    return counts
}

/** An invented update of an invented app. It only fills the page until a real one arrives, and is never saved. */
@Composable
fun rememberExample(): Proof {
    val resources = LocalResources.current
    return remember(resources) {
        Proof(
            "", resources.getString(R.string.example_app), "1.0", "2.0", 0,
            Revision(
                listOf(Line("new", resources.getString(R.string.example_new))),
                listOf(Change("changed", resources.getString(R.string.example_before), resources.getString(R.string.example_after))),
                listOf(Line("cut", resources.getString(R.string.example_cut))),
            ),
        )
    }
}
