package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Choice
import com.muthukumar.augur.engine.Moment
import com.muthukumar.augur.engine.RankerModel
import com.muthukumar.augur.engine.RankerTrainer
import com.muthukumar.augur.engine.Signal
import com.muthukumar.augur.engine.UsageLog
import com.muthukumar.augur.engine.Use
import java.time.ZoneId

/** One `Launch` row, as replay needs it. */
data class RLaunch(
    val id: Long,
    val ts: Long,
    val pkg: String,
    val screenOnId: Long,
    val homeOriginated: Boolean,
    /** Set for a shortcut launched through Augur: learned under `pkg/shortcutId`, like live. */
    val shortcutId: String? = null,
    /** `LaunchSource` name. */
    val source: String? = null,
) {
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"

    /** Opened from home by looking for it: what the row tries to have ready. The dock, the ongoing pill and peeks aren't. */
    val wanted: Boolean get() = homeOriginated && (source == null || source in LOOKED_FOR)

    fun toUse(placeId: Long?) = Use(id, ts, key, pkg, screenOnId, placeId, fromHome = homeOriginated && source != "ONGOING")

    private companion object { val LOOKED_FOR = setOf("PREDICTION_ROW", "SEARCH", "APP_LIST") }
}

/** The screen session's context (`ScreenOn` → `ContextSnapshot`) a launch happened in. */
data class RContext(val placeId: Long?, val motion: String, val headphones: Boolean, val charging: Boolean)

/** The raw rows replay reads: launches (in time order here) and their sessions' contexts. */
class ReplayData(launches: List<RLaunch>, val contexts: Map<Long, RContext>) {
    val launches: List<RLaunch> = launches.sortedWith(compareBy<RLaunch> { it.ts }.thenBy { it.id })
}

data class Window(val start: Long, val end: Long) {
    operator fun contains(ts: Long) = ts in start..end

    companion object {
        /** The held-out window: the [holdoutMs] before [end]. */
        fun endingAt(end: Long, holdoutMs: Long) = Window(end - holdoutMs, end)
    }
}

/**
 * How often the app you opened was where the row could show it, in percent: first in the row
 * ([top1]), on the row's first page ([onRow]). [rest] is [onRow] without your most-opened app: one
 * app that is always first hides how the other slots do. [mrr] is the mean of 1 ÷ rank.
 */
data class Metrics(val top1: Double, val onRow: Double, val rest: Double?, val mrr: Double, val n: Int)

/** One launch to predict: every candidate's signals and habit score just before it, and which one it was. */
class EvalPoint(val launchId: Long, val ts: Long, val keys: List<String>, val target: Int, val signals: Array<DoubleArray>, val habit: DoubleArray) {
    fun toChoice() = Choice(signals, target)
}

/**
 * Replays the log: at each launch you looked for on home, what would the row have offered just
 * before it? The candidates are the apps seen by then, plus the launched one, minus the docked ones,
 * which the row never shows. The dock's history isn't logged, so an app counts as docked from its
 * launch out of the dock until its next launch out of the row.
 *
 * Leakage-free by construction: a [Moment] reads only the launches before the one it predicts.
 */
class ReplayHarness(private val zone: ZoneId) {

    fun points(data: ReplayData, from: Long, until: Long): List<EvalPoint> {
        val log = UsageLog(zone)
        data.launches.forEach { log.add(it.toUse(data.contexts[it.screenOnId]?.placeId)) }
        val seen = sortedSetOf<String>()
        val docked = HashSet<String>()
        val out = ArrayList<EvalPoint>()
        data.launches.forEachIndexed { n, l ->
            if (l.ts > until) return out
            if (l.source == "PREDICTION_ROW") docked -= l.pkg
            if (l.ts >= from && l.wanted && l.pkg !in docked) {
                val keys = (seen + l.key).filter { it !in docked }.sorted()
                val m = Moment(log, l.ts, data.contexts[l.screenOnId]?.placeId, log.prevPkg(n), n)
                out += EvalPoint(
                    l.id, l.ts, keys, keys.indexOf(l.key),
                    signals = Array(keys.size) { i -> DoubleArray(Signal.entries.size).also { m.signals(keys[i], it) } },
                    habit = DoubleArray(keys.size) { m.habitScore(keys[it]) },
                )
            }
            if (l.source == "DOCK") docked += l.pkg
            seen += l.key
        }
        return out
    }

    /** The launched app's 1-based rank; ties go to the smaller key, as in `Ranker.rank`. [model] null: habit alone. */
    fun rank(p: EvalPoint, model: RankerModel?): Int {
        val score = if (model == null) p.habit else DoubleArray(p.keys.size) { model.score(p.signals[it]) }
        val t = score[p.target]
        return 1 + score.indices.count { it != p.target && (score[it] > t || (score[it] == t && it < p.target)) }
    }

    /** [slots]: the row's first page. */
    fun evaluate(points: List<EvalPoint>, model: RankerModel?, slots: Int): Metrics {
        if (points.isEmpty()) return Metrics(0.0, 0.0, null, 0.0, 0)
        val ranks = points.map { rank(it, model) }
        val favourite = points.groupingBy { it.keys[it.target] }.eachCount().maxWith(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }).key
        val others = ranks.filterIndexed { i, _ -> points[i].let { it.keys[it.target] } != favourite }
        fun share(l: List<Int>, top: Int) = 100.0 * l.count { it <= top } / l.size
        return Metrics(share(ranks, 1), share(ranks, slots), if (others.isEmpty()) null else share(others, slots), ranks.sumOf { 1.0 / it } / ranks.size, ranks.size)
    }
}

/** One row of a replay: which ranking, and how it did in the window. */
data class ResultRow(val label: String, val metrics: Metrics)

/**
 * [habitOnly]: the learned ranker lost to plain habit, so habit ranks the row until it wins again.
 * [reason] says it in numbers. [trainedOn]: how many launches the learned ranker had to learn from.
 */
data class ReplayReport(val window: Window, val slots: Int, val rows: List<ResultRow>, val habitOnly: Boolean, val reason: String, val trainedOn: Int) {
    fun metrics(label: String): Metrics = rows.first { it.label == label }.metrics
}

/**
 * The weekly check. The ranker is trained as it would have been when [Window] began (the 8 weeks
 * before it) and has to do at least as well in the window as habit alone.
 */
class ReplayRun(private val harness: ReplayHarness) {

    /** [prior]: what training starts from. The CLI passes zeros, because the shipped weights may have been fitted on the very window it scores. */
    fun run(data: ReplayData, window: Window, slots: Int, prior: RankerModel = RankerModel.SHIPPED): ReplayReport {
        val points = harness.points(data, window.start - TRAIN_WINDOW_MS, window.end)
        val (held, before) = points.partition { it.ts in window }
        val learned = RankerTrainer.train(before.map { it.toChoice() }, prior)
        val habit = harness.evaluate(held, null, slots)
        val mine = harness.evaluate(held, learned, slots)
        val shipped = harness.evaluate(held, RankerModel.SHIPPED, slots)
        val lost = held.size >= MIN_LAUNCHES && mine.onRow < habit.onRow - MARGIN_POINTS
        val reason = when {
            held.size < MIN_LAUNCHES -> "Checked weekly from $MIN_LAUNCHES launches a week; this week had ${held.size}"
            lost -> "Habit alone had your app ready %.0f%% of the time, what Augur learned %.0f%%".format(habit.onRow, mine.onRow)
            else -> "Your app was ready %.0f%% of the time, against %.0f%% by habit alone".format(mine.onRow, habit.onRow)
        }
        return ReplayReport(window, slots, listOf(ResultRow(LEARNED, mine), ResultRow(HABIT, habit), ResultRow(SHIPPED, shipped)), lost, reason, before.size)
    }

    companion object {
        const val LEARNED = "LEARNED"
        const val HABIT = "HABIT"
        const val SHIPPED = "SHIPPED"
        const val TRAIN_WINDOW_MS = Moment.WINDOW_MS
        /** Fewer launches than this in the window decide nothing. */
        const val MIN_LAUNCHES = 100
        /** A week of launches can't tell apart rankings closer than this. */
        const val MARGIN_POINTS = 1.0
    }
}
