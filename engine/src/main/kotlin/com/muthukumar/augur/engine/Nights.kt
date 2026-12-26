package com.muthukumar.augur.engine

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** When he usually puts the phone away for the night and first takes it up again, as minutes of the day. */
data class UsualNight(val bed: Int, val wake: Int) {
    /** The next [wake] after [now]. */
    fun wakeAfter(now: Long, zone: ZoneId): Long = nextAt(wake, now, zone)
}

/** Learns his nights from when the phone was used: the longest stretch without it, each evening to the next noon. */
object Nights {
    private const val NIGHTS = 14
    private const val AT_LEAST = 5
    /** Shorter than this he didn't sleep, or the log has a hole on both sides. */
    private const val SHORTEST_MS = 3L * 60 * 60 * 1000
    private const val LONGEST_MS = 14L * 60 * 60 * 1000
    private const val EVENING = 18
    private const val DAY_MINUTES = 24 * 60

    /** The middle of the last nights, or null before there are five. [log] is every app he opened. */
    fun usual(log: UsageLog, now: Long, zone: ZoneId): UsualNight? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val bed = ArrayList<Int>()
        val wake = ArrayList<Int>()
        for (back in 1..NIGHTS) {
            val evening = today.minusDays(back.toLong())
            val (from, to) = longestRest(log, evening, minOf(now, at(evening.plusDays(1), 14, zone)), zone) ?: continue
            bed += sinceEvening(from, zone)
            wake += sinceEvening(to, zone)
        }
        if (bed.size < AT_LEAST) return null
        return UsualNight(ofDay(middle(bed)), ofDay(middle(wake)))
    }

    private fun longestRest(log: UsageLog, evening: LocalDate, until: Long, zone: ZoneId): Pair<Long, Long>? {
        val start = log.before(at(evening, EVENING, zone))
        val end = log.before(until)
        var best: Pair<Long, Long>? = null
        for (i in start + 1 until end) {
            val rest = log.ts[i] - log.ts[i - 1]
            if (rest in SHORTEST_MS..LONGEST_MS && rest > (best?.let { it.second - it.first } ?: 0)) best = log.ts[i - 1] to log.ts[i]
        }
        return best
    }

    private fun at(day: LocalDate, hour: Int, zone: ZoneId): Long = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    /** Minutes since 18:00, so that 23:50 and 00:10 are next to each other. */
    private fun sinceEvening(ts: Long, zone: ZoneId): Int = Instant.ofEpochMilli(ts).atZone(zone).let { Math.floorMod(it.hour * 60 + it.minute - EVENING * 60, DAY_MINUTES) }
    private fun ofDay(sinceEvening: Int): Int = (sinceEvening + EVENING * 60) % DAY_MINUTES
    private fun middle(all: List<Int>): Int = all.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
}

/** The next time after [now] that the clock says [minute] of the day. */
fun nextAt(minute: Int, now: Long, zone: ZoneId): Long {
    val here = Instant.ofEpochMilli(now).atZone(zone)
    val today = here.toLocalDate().atTime(minute / 60, minute % 60).atZone(zone)
    return (if (today.isAfter(here)) today else here.toLocalDate().plusDays(1).atTime(minute / 60, minute % 60).atZone(zone)).toInstant().toEpochMilli()
}

/** How many minutes the clock is past [minute] at [now], from -12 hours to 12. */
fun minutesPast(minute: Int, now: Long, zone: ZoneId): Int {
    val here = Instant.ofEpochMilli(now).atZone(zone)
    return Math.floorMod(here.hour * 60 + here.minute - minute + 12 * 60, 24 * 60) - 12 * 60
}
