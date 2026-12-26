package com.muthukumar.augur.engine

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/** One phone call with [who], from either side. */
data class Call(val who: String, val ts: Long, val out: Boolean, val missed: Boolean)

/** How a chosen person stands right now. [due]: you two usually talk about now. [missedTs]: their missed call that nobody answered since. */
data class Standing(val who: String, val due: Boolean, val score: Double, val missedTs: Long?)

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

            // How many days ago it was about this time, by the clock on the wall, and how far from this time the call was.
            val minutes = Duration.between(Instant.ofEpochMilli(call.ts).atZone(zone).toLocalDateTime(), here).toMinutes()
            val back = (minutes / DAY_MINUTES).roundToInt()
            val off = abs(minutes - back * DAY_MINUTES)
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
}
