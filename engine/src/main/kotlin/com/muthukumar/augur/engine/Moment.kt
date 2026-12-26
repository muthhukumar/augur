package com.muthukumar.augur.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * What the ranker weighs, one number per app (see [Moment.signals]). The first six say how much you
 * use the app; the rest are lifts: how much more often than its average you open it at this time, at
 * this place, or after the app you were just in. Every app shares the same [weight] for a signal, so
 * a few weeks of launches are enough to learn them all.
 *
 * [weight] is what ships: fitted by the replay CLI on five weeks of real use (20 Nov – 26 Dec 2026), and
 * what the weekly training on the phone starts from.
 */
enum class Signal(val weight: Double, val clue: Clue) {
    /** Opens from home, halving every week. */
    HABIT(0.60, Clue.HABIT),
    /** Opens of any kind in the last few hours. */
    LATELY(0.36, Clue.HABIT),
    /** Open a moment ago (fades within the hour). */
    JUST_NOW(0.77, Clue.BEFORE),
    /** …and the phone was locked since: you're coming back to it. */
    BACK_TO_IT(0.88, Clue.BEFORE),
    /** The app you just left. */
    JUST_LEFT(-0.52, Clue.BEFORE),
    /** First opened in the last three days. */
    NEW(0.15, Clue.HABIT),
    /** Usual at this time of day, weekdays and weekends apart. */
    TIME(0.32, Clue.TIME),
    /** Usual at this place at about this time. */
    PLACE_TIME(0.45, Clue.PLACE),
    /** Usual at this place. */
    PLACE(0.32, Clue.PLACE),
    /** Usual after the app you were in (or first thing after unlocking), however it's opened. */
    AFTER(0.29, Clue.BEFORE),
    /** …and opened from home. */
    AFTER_FROM_HOME(0.42, Clue.BEFORE),
}

/** The [Signal]s in the four kinds a person would name. */
enum class Clue { HABIT, BEFORE, TIME, PLACE }

/**
 * One moment home may be looked at: everything the ranker needs about every app, read from the first
 * [n] launches of [log] in a single pass. It sees nothing after them, so replay can't leak.
 */
class Moment(private val log: UsageLog, private val now: Long, placeId: Long?, prevPkg: String?, n: Int = log.before(now)) {
    private val place = placeId ?: UsageLog.NO_PLACE
    private val prev = if (prevPkg == null) UsageLog.UNLOCK else log.indexOf(prevPkg)
    private val afterUnlock = prevPkg == null
    private val hour = log.hourAt(now)
    private val weekend = log.weekendAt(now)

    private val habit = DoubleArray(log.keys)
    private val lately = DoubleArray(log.keys)
    private val anyWeek = DoubleArray(log.keys)
    private val lastTs = LongArray(log.keys) { NEVER }
    /** Opens from home, fading over a month: the lifts' base rate, and the part of it that matches this moment. */
    private val base = DoubleArray(log.keys)
    private val atTime = DoubleArray(log.keys)
    private val atPlaceTime = DoubleArray(log.keys)
    private val atPlace = DoubleArray(log.keys)
    private val opens = DoubleArray(log.keys)
    private val after = DoubleArray(log.keys)
    private val homeOpens = DoubleArray(log.keys)
    private val homeAfter = DoubleArray(log.keys)
    /** Plain counts for the reasons ("9 of your 20 opens"). */
    private val timeHits = IntArray(log.keys)
    private val placeHits = IntArray(log.keys)
    private val latelyHits = IntArray(log.keys)

    private val timeShare: Double
    private val placeTimeShare: Double
    private val placeShare: Double
    private val afterShare: Double
    private val homeAfterShare: Double

    init {
        var i = n - 1
        while (i >= 0 && now - log.ts[i] <= WINDOW_MS) {
            val a = log.app[i]
            val age = (now - log.ts[i]).coerceAtLeast(0).toDouble()
            if (lastTs[a] == NEVER) lastTs[a] = log.ts[i]
            anyWeek[a] += half(age, WEEK_MS)
            if (age < LATELY_MS * 12) lately[a] += half(age, LATELY_MS) // past 12 half-lives it's nothing
            if (age <= LATELY_MS) latelyHits[a]++
            val follows = log.prev[i] == prev
            opens[a]++
            if (follows) after[a]++
            if (log.home[i]) {
                habit[a] += half(age, WEEK_MS)
                homeOpens[a]++
                if (follows) homeAfter[a]++
                val w = half(age, MONTH_MS)
                base[a] += w
                val apart = abs(log.hour[i] - hour).let { minOf(it, 24f - it) }.toDouble()
                val here = log.place[i] == place
                if (here) { atPlace[a] += w; placeHits[a]++ }
                if (apart < TIME_CUTOFF_H) {
                    if (log.weekend[i] == weekend) {
                        atTime[a] += w * exp(-apart * apart / 2)
                        if (apart <= 1) timeHits[a]++
                    }
                    if (here) atPlaceTime[a] += w * exp(-apart * apart / 8)
                }
            }
            i--
        }
        for (k in habit.indices) if (lastTs[k] == NEVER) log.seed(k)?.let { (count, last) ->
            val c = count * half((now - last).coerceAtLeast(0).toDouble(), WEEK_MS)
            habit[k] = c
            anyWeek[k] = c
        }
        val total = base.sum()
        timeShare = share(atTime.sum(), total)
        placeTimeShare = share(atPlaceTime.sum(), total)
        placeShare = share(atPlace.sum(), total)
        afterShare = share(after.sum(), opens.sum())
        homeAfterShare = share(homeAfter.sum(), homeOpens.sum())
    }

    /** Fills [out] with [key]'s signals, in [Signal] order. An app never opened gets the emptiest of each. */
    fun signals(key: String, out: DoubleArray) {
        val k = log.indexOf(key).takeIf { it >= 0 && it < habit.size }
        if (k == null) {
            out.fill(0.0)
            out[Signal.HABIT.ordinal] = ln(HABIT_FLOOR)
            out[Signal.LATELY.ordinal] = ln(LATELY_FLOOR)
            return
        }
        val recent = recency(k)
        out[Signal.HABIT.ordinal] = ln(habit[k] + HABIT_FLOOR)
        out[Signal.LATELY.ordinal] = ln(lately[k] + LATELY_FLOOR)
        out[Signal.JUST_NOW.ordinal] = recent
        out[Signal.BACK_TO_IT.ordinal] = if (afterUnlock) recent else 0.0
        out[Signal.JUST_LEFT.ordinal] = if (k == prev) 1.0 else 0.0
        out[Signal.NEW.ordinal] = if (lastTs[k] != NEVER && now - log.firstTs(k) < NEW_MS) 1.0 else 0.0
        out[Signal.TIME.ordinal] = lift(atTime[k], base[k] * timeShare)
        out[Signal.PLACE_TIME.ordinal] = lift(atPlaceTime[k], base[k] * placeTimeShare)
        out[Signal.PLACE.ordinal] = lift(atPlace[k], base[k] * placeShare)
        out[Signal.AFTER.ordinal] = lift(after[k], opens[k] * afterShare)
        out[Signal.AFTER_FROM_HOME.ordinal] = lift(homeAfter[k], homeOpens[k] * homeAfterShare)
    }

    /**
     * How often and how lately, and nothing else: the ranking Augur had before it learned the rest.
     * The learned ranker has to beat it on replay, and it ranks the row when it doesn't.
     */
    fun habitScore(key: String): Double {
        val k = log.indexOf(key).takeIf { it >= 0 && it < habit.size } ?: return ln(HABIT_ONLY_FLOOR)
        return ln(anyWeek[k] + HABIT_ONLY_FLOOR) + recency(k)
    }

    /** The evidence behind [signal] for [key], or null when it says nothing worth reading. */
    fun reason(signal: Signal, key: String): Reason? {
        val k = log.indexOf(key).takeIf { it >= 0 && it < habit.size } ?: return null
        return when (signal) {
            Signal.HABIT -> if (habit[k] >= 1) Reason.Frequent(habit[k]) else null
            Signal.LATELY -> if (latelyHits[k] >= 2) Reason.Lately(latelyHits[k]) else null
            Signal.JUST_NOW, Signal.BACK_TO_IT -> if (recency(k) >= RECENT) Reason.Recent(now - lastTs[k]) else null
            Signal.JUST_LEFT -> null
            Signal.NEW -> Reason.New(now - log.firstTs(k))
            Signal.TIME -> if (timeHits[k] >= MIN_HITS) Reason.AtTime(weekend, hour.roundToInt() % 24, timeHits[k], homeOpens[k].toInt()) else null
            Signal.PLACE_TIME, Signal.PLACE ->
                if (place != UsageLog.NO_PLACE && placeHits[k] >= MIN_HITS) Reason.AtPlace(place, placeHits[k], homeOpens[k].toInt()) else null
            Signal.AFTER, Signal.AFTER_FROM_HOME -> when {
                after[k] < MIN_HITS -> null
                afterUnlock -> Reason.After(Features.UNLOCK, after[k], opens[k])
                else -> Reason.After(log.nameOf(prev), after[k], opens[k])
            }
        }
    }

    private fun recency(k: Int): Double = if (lastTs[k] == NEVER) 0.0 else exp(-(now - lastTs[k]).coerceAtLeast(0) / RECENT_MS)

    /**
     * How much more often than expected, as a log ratio. One imaginary open on both sides keeps an
     * app with little history near 0 until there is evidence, however high its raw share is.
     */
    private fun lift(seen: Double, expected: Double) = ln((seen + 1) / (expected + 1))

    private fun share(part: Double, whole: Double) = if (whole > 0) part / whole else 0.0
    private fun half(age: Double, halfLife: Double) = exp(-LN2 * age / halfLife)

    companion object {
        private const val HOUR_MS = 3_600_000.0
        private const val LN2 = 0.6931471805599453
        private const val WEEK_MS = 7 * 24 * HOUR_MS
        private const val MONTH_MS = 28 * 24 * HOUR_MS
        private const val LATELY_MS = 6 * HOUR_MS
        private const val RECENT_MS = HOUR_MS / 2
        private const val NEW_MS = 72 * HOUR_MS
        /** Launches older than 8 weeks say nothing about now, and leaving them out caps the work. */
        const val WINDOW_MS = 8L * 7 * 24 * 3_600_000
        /** Beyond this many hours apart the time kernels are 0 for all purposes. */
        private const val TIME_CUTOFF_H = 9.0
        private const val HABIT_FLOOR = 0.5
        private const val LATELY_FLOOR = 0.1
        private const val HABIT_ONLY_FLOOR = 0.1
        /** "Opened 12 min ago" is a reason within about 70 minutes. */
        private const val RECENT = 0.1
        private const val MIN_HITS = 2
        private const val NEVER = Long.MIN_VALUE
    }
}
