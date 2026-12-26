package com.muthukumar.augur.engine

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/** One phone call with [who], from either side. */
data class Call(val who: String, val ts: Long, val out: Boolean, val missed: Boolean)

/** How a chosen person stands right now. [due]: you two usually talk about now. [missedTs]: their missed call that nobody answered since. */
data class Standing(val who: String, val due: Boolean, val score: Double, val missedTs: Long?)

/** When two people usually talk: about [minute] of the day, on most days, or on one day of the week. */
data class TalkTime(val minute: Int, val weekday: DayOfWeek?)

/**
 * Ranks chosen people by who you usually talk to right now and who you owe a call back.
 * Both directions and missed calls count toward habits and score; today's own calls do not build a habit.
 */
object Calling {
    /** How far back habits look for daily calls. */
    const val HABIT_DAYS = 14
    /** How many past same weekdays habits look at (8 weeks = 56 days). */
    const val SAME_WEEKDAYS = 8
    /** How far back calls add to the score. */
    const val SCORE_DAYS = 56
    /** "About now": minutes either side of this time of day. */
    const val NEAR_MINUTES = 45.0
    /** Distinct days (or same weekdays) with a call about now needed to be due. */
    const val MIN_DAYS = 3
    /** After talking (not missed), they are not due again for this long. */
    const val REST_MS = 2 * 60 * 60 * 1000L
    /** Recency halves every this many days. */
    const val HALF_LIFE_DAYS = 14.0
    /** Floor added to closeness in time of day so frequent people still rank outside their hour. */
    const val TIME_FLOOR = 0.15
    /** A missed call stays flagged for this long if no call happened after it. */
    const val MISSED_MS = 24 * 60 * 60 * 1000L

    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val DAY_MINUTES = 24 * 60.0

    private class Tally {
        /** How many days back they talked about now. */
        val days = HashSet<Int>()
        var talkedTs = Long.MIN_VALUE
        var missedTs = Long.MIN_VALUE
        var score = 0.0
    }

    /** Every person in [chosen] exactly once: unanswered missed first, then due, then score, then chosen order. */
    fun rank(calls: List<Call>, chosen: List<String>, now: Long, zone: ZoneId): List<Standing> {
        val tallies = chosen.associateWithTo(LinkedHashMap()) { Tally() }
        val here = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
        for (call in calls) {
            val tally = tallies[call.who] ?: continue
            if (call.ts > now) continue
            if (call.missed) tally.missedTs = maxOf(tally.missedTs, call.ts) else tally.talkedTs = maxOf(tally.talkedTs, call.ts)

            val (back, delta) = ago(Instant.ofEpochMilli(call.ts).atZone(zone).toLocalDateTime(), here)
            val off = abs(delta)
            if (back > SCORE_DAYS) continue
            tally.score += 0.5.pow((now - call.ts) / (HALF_LIFE_DAYS * DAY_MS)) * (TIME_FLOOR + exp(-0.5 * (off / NEAR_MINUTES).pow(2)))
            if (back >= 1 && off <= NEAR_MINUTES) tally.days += back
        }
        return tallies.map { (who, t) ->
            val habit = t.days.count { it <= HABIT_DAYS } >= MIN_DAYS || t.days.count { it % 7 == 0 && it <= SAME_WEEKDAYS * 7 } >= MIN_DAYS
            Standing(
                who, due = habit && t.talkedTs <= now - REST_MS, t.score,
                missedTs = t.missedTs.takeIf { it > t.talkedTs && now - it < MISSED_MS },
            )
        }.sortedWith(compareByDescending<Standing> { it.missedTs != null }.thenByDescending { it.due }.thenByDescending { it.score })
    }

    /** For everyone in [calls] with a habit, when they usually talk: daily on most recent days, else one weekday. */
    fun times(calls: List<Call>, now: Long, zone: ZoneId): Map<String, TalkTime> {
        val here = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
        val today = here.toLocalDate()
        val byWho = LinkedHashMap<String, ArrayList<LocalDateTime>>()
        for (call in calls) {
            if (call.ts > now) continue
            val at = Instant.ofEpochMilli(call.ts).atZone(zone).toLocalDateTime()
            if (ago(at, here).first > SAME_WEEKDAYS * 7 + 1) continue
            byWho.getOrPut(call.who) { ArrayList() } += at
        }
        val out = LinkedHashMap<String, TalkTime>()
        for ((who, ats) in byWho) {
            val centers = ats.mapTo(LinkedHashSet()) { it.hour * 60 + it.minute }
            val habit = bestWindow(ats, centers, today, HABIT_DAYS, HABIT_DAYS / 2, byWeekday = false)
                ?: bestWindow(ats, centers, today, SAME_WEEKDAYS * 7, MIN_DAYS, byWeekday = true)
            if (habit != null) out[who] = habit
        }
        return out
    }

    /** Days before [target] by the clock on the wall, and minutes after (negative: before) that time of day. */
    private fun ago(at: LocalDateTime, target: LocalDateTime): Pair<Int, Double> {
        val minutes = Duration.between(at, target).toMinutes()
        val back = (minutes / DAY_MINUTES).roundToInt()
        return back to (back * DAY_MINUTES - minutes)
    }

    /** Best window centered on one of [centers]: most distinct days (at least [minDays]), ties by smallest average offset. */
    private fun bestWindow(
        ats: List<LocalDateTime>,
        centers: Set<Int>,
        today: LocalDate,
        maxBack: Int,
        minDays: Int,
        byWeekday: Boolean,
    ): TalkTime? {
        var best: TalkTime? = null
        var bestDays = minDays - 1
        var bestSpread = Double.POSITIVE_INFINITY
        for (center in centers) {
            val target = today.atTime(center / 60, center % 60)
            val buckets = if (byWeekday) 7 else 1
            val days = Array(buckets) { HashSet<Int>() }
            val deltas = Array(buckets) { ArrayList<Double>() }
            for (at in ats) {
                val (back, delta) = ago(at, target)
                if (back !in 1..maxBack || abs(delta) > NEAR_MINUTES) continue
                val bucket = if (byWeekday) today.minusDays(back.toLong()).dayOfWeek.ordinal else 0
                days[bucket] += back
                deltas[bucket] += delta
            }
            for (bucket in 0 until buckets) {
                val count = days[bucket].size
                if (count < minDays || count < bestDays) continue
                val list = deltas[bucket]
                val spread = list.sumOf(::abs) / list.size
                if (count > bestDays || spread < bestSpread) {
                    list.sort()
                    val n = list.size
                    val mid = if (n % 2 == 1) list[n / 2] else (list[n / 2 - 1] + list[n / 2]) / 2.0
                    val minute = Math.floorMod(((center + mid) / 15.0).roundToInt() * 15, DAY_MINUTES.toInt())
                    best = TalkTime(minute, if (byWeekday) DayOfWeek.entries[bucket] else null)
                    bestDays = count
                    bestSpread = spread
                }
            }
        }
        return best
    }
}
