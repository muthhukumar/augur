package com.muthukumar.augur.feature.settings

import com.muthukumar.augur.core.context.DayReady
import com.muthukumar.augur.core.context.LearnStep
import com.muthukumar.augur.core.context.Learned
import com.muthukumar.augur.core.context.WeekHour
import com.muthukumar.augur.core.data.ModelInfo
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.settings.RankerState
import com.muthukumar.augur.engine.Clue
import com.muthukumar.augur.eval.ReplayRun
import java.time.ZoneId
import kotlin.math.roundToInt

/** What was read for the page: [learned] stays up while it is read again; [problem] says why the last read failed. */
data class LearnedRead(val learned: Learned? = null, val problem: String? = null)

/** Of the apps you looked for on home, how many were already in front of you. */
internal data class Ready(val ready: Int, val wanted: Int) {
    /** "7 of 10" when there are more than ten to count, otherwise the counts themselves. All or none is only said when it is so. */
    val words: String
        get() = when {
            wanted <= 10 -> "$ready of $wanted"
            ready == 0 || ready == wanted -> "${if (ready == 0) 0 else 10} of 10"
            else -> "${(10f * ready / wanted).roundToInt().coerceIn(1, 9)} of 10"
        }
}

internal fun List<DayReady>.total() = Ready(sumOf { it.ready }, sumOf { it.wanted })

/** The last 7 days of the 28. */
internal fun List<DayReady>.lastWeek() = takeLast(7).total()

/** Fewer apps looked for than this in 28 days make no picture worth reading. */
private const val ENOUGH = 10

internal val Learned.enoughDays: Boolean get() = days.sumOf { it.wanted } >= ENOUGH
internal val Learned.enoughWeek: Boolean get() = week.sumOf { it.opens } >= ENOUGH

/** What is said in place of a picture that needs more days. */
internal fun needsDaysWords(launches: Int): String = when (launches) {
    0 -> "Augur hasn't seen you open an app yet."
    else -> "Augur has seen ${countWords(launches, "launch", "launches")} so far."
}

/** The hour with the most opens, null when nothing was opened. */
internal fun List<WeekHour>.busiest(): Int? = indices.maxByOrNull { this[it].opens }?.takeIf { this[it].opens > 0 }

/** [WeekHour.opens] counts every app, so the app is named as the one opened most, not as the one opened that often. */
internal fun hourDetail(hour: WeekHour, app: String?): String = when {
    hour.opens == 0 -> "Nothing opened"
    app == null -> countWords(hour.opens, "open")
    hour.opens == 1 -> "$app, 1 open"
    else -> "${countWords(hour.opens, "open")}, $app the most"
}

/** One kind of clue's part of the bar. The [percent]s of all four add up to 100. */
internal data class ClueShare(val clue: Clue, val share: Float, val percent: Int)

/** Biggest first; empty when nothing has been measured. */
internal fun clueShares(clues: Map<Clue, Double>): List<ClueShare> {
    val total = clues.values.sum()
    if (total <= 0) return emptyList()
    val exact = clues.mapValues { it.value / total * 100 }
    val left = 100 - exact.values.sumOf { it.toInt() }
    // The points lost to rounding go to the shares that lost the most.
    val up = exact.entries.sortedByDescending { it.value - it.value.toInt() }.take(left).map { it.key }
    return exact.entries.sortedByDescending { it.value }
        .map { (clue, p) -> ClueShare(clue, (p / 100).toFloat(), p.toInt() + if (clue in up) 1 else 0) }
}

/** A way of picking apps, and how many of every 100 it would have had ready. */
internal data class CheckBar(val name: String, val ready: Int, val inUse: Boolean)

/** The last weekly check and the last training, in words. */
internal data class CheckWords(val headline: String, val detail: String, val trained: String, val bars: List<CheckBar>)

internal fun checkWords(ranker: RankerState, run: List<ReplayResult>, model: ModelInfo?, now: Long, zone: ZoneId): CheckWords {
    val trained = model?.let { "Learned from ${countWords(it.examples, "launch", "launches")} on ${dateWords(it.trainedTs, zone)}." }
        ?: "Nothing learned on this phone yet. Until then Augur uses what it came with."
    val first = run.firstOrNull() ?: return CheckWords(
        "Not checked yet", "Once a week, while the phone charges and rests, Augur learns from your launches and checks itself.", trained, emptyList(),
    )
    if (first.nEvents == 0) return CheckWords("Nothing to check yet", "You didn't look for an app on home in the week before ${dateWords(first.windowEnd, zone)}.", trained, emptyList())
    fun ready(label: String) = run.firstOrNull { it.rung == label }?.top4?.roundToInt()
    val learned = ready(ReplayRun.LEARNED)
    val habit = ready(ReplayRun.HABIT)
    val bars = listOfNotNull(
        learned?.let { CheckBar("What it learned here", it, !ranker.habitOnly) },
        ready(ReplayRun.SHIPPED)?.let { CheckBar("What it came with", it, false) },
        habit?.let { CheckBar("Habit alone", it, ranker.habitOnly) },
    )
    val on = "Checked on ${countWords(first.nEvents, "launch", "launches")}, ${dateWords(first.windowStart, zone)} to ${dateWords(first.windowEnd, zone)}."
    if (first.nEvents < ReplayRun.MIN_LAUNCHES) return CheckWords(
        "Too few launches to compare", "$on A fair comparison takes ${ReplayRun.MIN_LAUNCHES}, so nothing was decided from it.", trained, bars,
    )
    val week = if (now - first.windowEnd < WEEK_MS) "Last week" else "In the week to ${dateWords(first.windowEnd, zone)}"
    val headline = when {
        learned == null || habit == null -> "Checked"
        ranker.habitOnly -> "$week habit alone did better: $habit of every 100 apps ready, against $learned. Habit picks the apps until the next check."
        learned == habit -> "$week $learned of every 100 apps would have been ready. By habit alone it would have been the same."
        else -> "$week $learned of every 100 apps would have been ready. By habit alone it would have been $habit."
    }
    return CheckWords(headline, on, trained, bars)
}

private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

/** One picture of "Learn now". */
sealed interface LearnScene {
    data class Step(val step: LearnStep) : LearnScene
    data class Stopped(val why: String) : LearnScene
}

/** One press of "Learn now" and all that has happened since, oldest first. The page plays it at a readable pace. */
data class LearnRun(val id: Int, val scenes: List<LearnScene>)

/** What the result says once "Learn now" is through. */
internal fun doneWords(done: LearnStep.Done): Pair<String, String> = when {
    done.launches == 0 -> "Nothing to check yet" to "You didn't look for an app on home in the last 7 days."
    done.launches < ReplayRun.MIN_LAUNCHES -> "Done" to "Checked on ${countWords(done.launches, "launch", "launches")}, too few to compare fairly."
    else -> "${done.learned.roundToInt()} of every 100 ready" to "By habit alone: ${done.habit.roundToInt()}" + if (done.habitOnly) ". Habit picks the apps for now." else "."
}

/** How the row behaves at [stickiness], in words. */
internal fun steadyWords(stickiness: Double): String =
    if (stickiness <= 1.0) "The likeliest app always takes the place, so the row changes often."
    else "Another app takes the place only when it's ${"%.1f".format(stickiness)} times as likely to be the one you want."
