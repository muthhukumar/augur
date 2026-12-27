package com.muthukumar.augur.engine

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** An app usually opened about now: on [days] of the last [of] days. */
data class Habit(val pkg: String, val days: Int, val of: Int)

/**
 * The app you usually open about this minute, counted in days instead of learned weights, so home
 * can say why it offers it. A day starts at 04:00, so an evening habit after midnight stays in the
 * same day; the window is half an hour either side of this minute. It is a habit when it happened
 * on enough days, often enough, and well more often than chance alone would put an open there.
 * Once opened it is done for now, unless he usually comes back to it (a second payment): then it
 * stays for as long as that takes him ([backWithin]).
 * One pass over the log, and a second only for an app just opened, is cheap enough to ask once a minute.
 */
object Habits {
    /** At most this many finished days are looked at. */
    private const val SPAN_DAYS = 28
    /** Fewer finished days than this and there is nothing to count yet. */
    private const val MIN_DAYS = 7
    /** A day starts at this hour. */
    private const val DAY_START_HOUR = 4
    /** "About now": this many minutes either side of this minute of the day. */
    private const val WINDOW_MINUTES = 30
    private const val DAY_MINUTES = 24 * 60
    private const val DAY_START_MINUTES = DAY_START_HOUR * 60
    /** Days out of the finished ones it has to have happened on. */
    private const val MIN_HITS = 5
    /** Share of the finished days it has to have happened on. */
    private const val MIN_SHARE = 0.6
    /** How much likelier than chance alone it has to be. */
    private const val CHANCE = 2.0
    /** An app he is done with isn't offered again for this long. Opened again later than this, it is another visit. */
    private const val REST_MS = WINDOW_MINUTES * 60_000L
    /** Share of the days with the habit he has to have come back on for it to stay once opened. */
    private const val MIN_BACK = 0.5

    fun now(log: UsageLog, now: Long, zone: ZoneId): Habit? {
        if (log.size == 0) return null
        val today = dayOf(now, zone)
        val first = dayOf(log.ts[0], zone)
        val finished = ChronoUnit.DAYS.between(first, today)
        if (finished < MIN_DAYS) return null
        val days = minOf(finished, SPAN_DAYS.toLong()).toInt()
        val start = today.minusDays(days.toLong())
        val startTs = startOf(start, zone)
        val endTs = startOf(today, zone)
        val startDay = start.toEpochDay()
        val target = minuteOf(now, zone)
        val keys = log.keys
        val opens = IntArray(keys * days)
        var total = 0
        var inWindow = 0
        val hits = IntArray(keys)
        val hitDays = BooleanArray(keys * days)
        for (i in log.before(startTs) until log.before(endTs)) {
            val ts = log.ts[i]
            val local = localMinute(ts, zone)
            val day = (Math.floorDiv(local - DAY_START_MINUTES, DAY_MINUTES.toLong()) - startDay).toInt()
            val minute = Math.floorMod(local - DAY_START_MINUTES, DAY_MINUTES.toLong()).toInt()
            val pkg = log.pkgAt(i)
            val slot = pkg * days + day
            opens[slot]++
            total++
            if (near(minute, target)) {
                inWindow++
                if (!hitDays[slot]) {
                    hitDays[slot] = true
                    hits[pkg]++
                }
            }
        }
        if (total == 0) return null
        // When each app was last opened, or 0 when that is longer ago than REST_MS.
        val opened = LongArray(keys)
        var i = log.before(now + 1) - 1
        val restFrom = now - REST_MS
        while (i >= 0 && log.ts[i] >= restFrom) {
            val pkg = log.pkgAt(i)
            if (opened[pkg] == 0L) opened[pkg] = log.ts[i]
            i--
        }
        val q = inWindow.toDouble() / total
        val miss = 1.0 - q
        var best: Habit? = null
        var bestShare = 0.0
        var bestChance = 0.0
        for (pkg in 0 until keys) {
            val hit = hits[pkg]
            if (hit < MIN_HITS) continue
            val share = hit.toDouble() / days
            if (share < MIN_SHARE) continue
            var expected = 0.0
            for (d in 0 until days) {
                val dayOpens = opens[pkg * days + d]
                if (dayOpens > 0) expected += 1.0 - Math.pow(miss, dayOpens.toDouble())
            }
            expected /= days
            if (share < CHANCE * expected) continue
            if (opened[pkg] != 0L && now - opened[pkg] >= backWithin(log, pkg, startTs, endTs, target, zone)) continue
            val chance = share / expected
            if (share > bestShare || (share == bestShare && chance > bestChance)) {
                best = Habit(log.nameOf(pkg), hit, days)
                bestShare = share
                bestChance = chance
            }
        }
        return best
    }

    /**
     * How long after opening [pkg] he comes back to it, or 0 when on most days he doesn't. A day counts
     * by its longest wait between two opens about [target], so on nine in ten of the days he came
     * back, the app was still offered every time he did.
     */
    private fun backWithin(log: UsageLog, pkg: Int, startTs: Long, endTs: Long, target: Int, zone: ZoneId): Long {
        val waits = ArrayList<Long>()
        var day = Long.MIN_VALUE
        var last = 0L
        for (i in log.before(startTs) until log.before(endTs)) {
            if (log.pkgAt(i) != pkg) continue
            val ts = log.ts[i]
            val local = localMinute(ts, zone) - DAY_START_MINUTES
            if (!near(Math.floorMod(local, DAY_MINUTES.toLong()).toInt(), target)) continue
            val on = Math.floorDiv(local, DAY_MINUTES.toLong())
            if (on != day) {
                day = on
                waits += 0L
            } else {
                // Sooner than anyone can leave and return, it is one open that was logged twice.
                val wait = ts - last
                if (wait > Bounce.BOUNCE_MS && wait <= REST_MS && wait > waits.last()) waits[waits.lastIndex] = wait
            }
            last = ts
        }
        val back = waits.filter { it > 0 }.sorted()
        return if (back.isEmpty() || back.size < MIN_BACK * waits.size) 0 else back[back.size * 9 / 10]
    }

    /** Whether two minutes of the day are "about" the same, also across the start of the day. */
    private fun near(minute: Int, target: Int): Boolean =
        abs(minute - target).let { it <= WINDOW_MINUTES || it >= DAY_MINUTES - WINDOW_MINUTES }

    private fun dayOf(ts: Long, zone: ZoneId): LocalDate {
        val at = Instant.ofEpochMilli(ts).atZone(zone)
        return if (at.hour < DAY_START_HOUR) at.toLocalDate().minusDays(1) else at.toLocalDate()
    }

    private fun startOf(day: LocalDate, zone: ZoneId): Long =
        day.atTime(DAY_START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()

    /** Minutes since local midnight, from the zone's offset at [ts]. */
    private fun localMinute(ts: Long, zone: ZoneId): Long =
        Math.floorDiv(ts / 1000 + zone.rules.getOffset(Instant.ofEpochMilli(ts)).totalSeconds, 60L)

    /** The minute of the habit day [ts] happened at, counted from [DAY_START_HOUR]. */
    private fun minuteOf(ts: Long, zone: ZoneId): Int =
        Math.floorMod(localMinute(ts, zone) - DAY_START_MINUTES, DAY_MINUTES.toLong()).toInt()
}
