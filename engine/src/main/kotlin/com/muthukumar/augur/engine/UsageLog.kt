package com.muthukumar.augur.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/** One launch as the ranker learns from it. [key] is [Cand.key]; [pkg] is what later launches have as their previous app. */
data class Use(
    val id: Long,
    val ts: Long,
    val key: String,
    val pkg: String,
    /** The screen session it happened in: the previous app is looked up inside it. */
    val session: Long,
    val placeId: Long?,
    /** Opened from home (row, dock, search, …), as opposed to a link, a notification or recents. */
    val fromHome: Boolean,
)

/**
 * Every launch the ranker learns from, in `(ts, id)` order, in primitive arrays. It is the only
 * state of the ranker: a [Moment] reads it in one pass, so there are no derived counts to keep in
 * step, and replay ranks a past moment by reading the same log up to it.
 *
 * Launches can arrive late (home writes its own launch before the system reports the ones around
 * it). [add] puts each in its place and mends the previous app of the launch after it, so the log is
 * the same whatever order it was filled in.
 */
class UsageLog(zone: ZoneId) {
    private val rules = zone.rules

    var size = 0
        private set
    private var ids = LongArray(CAPACITY)
    internal var ts = LongArray(CAPACITY)
    internal var app = IntArray(CAPACITY)
    private var pkgs = IntArray(CAPACITY)
    /** The previous app in the same screen session, or [UNLOCK]. */
    internal var prev = IntArray(CAPACITY)
    private var sessions = LongArray(CAPACITY)
    internal var place = LongArray(CAPACITY)
    internal var home = BooleanArray(CAPACITY)
    internal var hour = FloatArray(CAPACITY)
    internal var weekend = BooleanArray(CAPACITY)

    private val index = HashMap<String, Int>()
    private val names = ArrayList<String>()
    /** When each key was first opened, over everything ever added. */
    private var first = LongArray(CAPACITY)
    /** Uses from before the log began (onboarding reads 30 days of usage stats): they count until the key has a launch of its own. */
    private val seeds = HashMap<Int, Pair<Double, Long>>()

    /** How many distinct keys the log knows (apps, shortcuts, and apps only seen as a previous app). */
    val keys: Int get() = names.size

    fun indexOf(key: String): Int = index[key] ?: -1
    fun nameOf(i: Int): String = names[i]
    internal fun firstTs(i: Int): Long = first[i]
    internal fun seed(i: Int): Pair<Double, Long>? = seeds[i]

    fun seed(key: String, count: Double, lastTs: Long) { seeds[key(key)] = count to lastTs }

    fun add(u: Use) {
        if (size == ids.size) grow()
        var at = size
        while (at > 0 && (ts[at - 1] > u.ts || (ts[at - 1] == u.ts && ids[at - 1] > u.id))) at--
        if (at < size) shift(at)
        size++
        val key = key(u.key)
        val pkg = key(u.pkg)
        ids[at] = u.id
        ts[at] = u.ts
        app[at] = key
        pkgs[at] = pkg
        sessions[at] = u.session
        place[at] = u.placeId ?: NO_PLACE
        home[at] = u.fromHome
        val minute = localMinute(u.ts)
        hour[at] = (minute % DAY_MINUTES) / 60f
        weekend[at] = isWeekend(minute)
        prev[at] = lastIn(u.session, at)
        // A late launch is now the previous app of the next one in its session.
        var next = at + 1
        while (next < size && ts[next] - u.ts <= SESSION_MAX_MS) {
            if (sessions[next] == u.session) { prev[next] = pkg; break }
            next++
        }
        if (u.ts < first[key]) first[key] = u.ts
    }

    /** The app opened before launch [i] in its screen session, or null when it was the first after an unlock. */
    fun prevPkg(i: Int): String? = prev[i].takeIf { it != UNLOCK }?.let { names[it] }

    /** The last app opened in [session] before position [before], or [UNLOCK]. */
    private fun lastIn(session: Long, before: Int): Int {
        var i = before - 1
        while (i >= 0 && ts[before] - ts[i] <= SESSION_MAX_MS) {
            if (sessions[i] == session) return pkgs[i]
            i--
        }
        return UNLOCK
    }

    /** How often [key] was opened in each hour of the day in the [Moment.WINDOW_MS] before [now]. */
    fun hours(key: String, now: Long): List<Int> {
        val counts = IntArray(24)
        val i = indexOf(key)
        if (i >= 0) for (n in before(now - Moment.WINDOW_MS) until size) if (app[n] == i) counts[hour[n].toInt()]++
        return counts.asList()
    }

    /** The launches of [keys] since [from], each as listening of no length. */
    internal fun opens(keys: Set<String>, from: Long): List<Listen> {
        val wanted = keys.mapNotNullTo(HashSet()) { index[it] }
        if (wanted.isEmpty()) return emptyList()
        return (before(from) until size).filter { app[it] in wanted }.map { Listen(names[app[it]], ts[it], ts[it], place[it].takeIf { p -> p != NO_PLACE }) }
    }

    /** Whether anything was opened at [placeId] from [from] to [until]. */
    internal fun usedAt(placeId: Long?, from: Long, until: Long): Boolean =
        (before(from) until before(until)).any { place[it] == (placeId ?: NO_PLACE) }

    /** How many launches happened before [now] (what a ranking made then may read). */
    fun before(now: Long): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (ts[mid] < now) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** The local time of day in hours (0–24) and whether it's a weekend, at [now]. */
    internal fun hourAt(now: Long): Float = (localMinute(now) % DAY_MINUTES) / 60f
    internal fun weekendAt(now: Long): Boolean = isWeekend(localMinute(now))

    /** Minutes since a Monday 00:00 long ago, local time. */
    private fun localMinute(at: Long): Long {
        val offset = rules.getOffset(Instant.ofEpochMilli(at)).totalSeconds
        return Math.floorDiv(at / 1000 + offset, 60L) + MONDAY_MINUTES
    }

    private fun isWeekend(minute: Long) = (minute / DAY_MINUTES) % 7 >= DayOfWeek.SATURDAY.value - 1

    private fun key(name: String): Int = index.getOrPut(name) {
        if (names.size == first.size) first = first.copyOf(first.size * 2)
        first[names.size] = Long.MAX_VALUE
        names += name
        names.size - 1
    }

    private fun shift(at: Int) {
        val n = size - at
        System.arraycopy(ids, at, ids, at + 1, n)
        System.arraycopy(ts, at, ts, at + 1, n)
        System.arraycopy(app, at, app, at + 1, n)
        System.arraycopy(pkgs, at, pkgs, at + 1, n)
        System.arraycopy(prev, at, prev, at + 1, n)
        System.arraycopy(sessions, at, sessions, at + 1, n)
        System.arraycopy(place, at, place, at + 1, n)
        System.arraycopy(home, at, home, at + 1, n)
        System.arraycopy(hour, at, hour, at + 1, n)
        System.arraycopy(weekend, at, weekend, at + 1, n)
    }

    private fun grow() {
        val n = ids.size * 2
        ids = ids.copyOf(n); ts = ts.copyOf(n); app = app.copyOf(n); pkgs = pkgs.copyOf(n); prev = prev.copyOf(n)
        sessions = sessions.copyOf(n); place = place.copyOf(n); home = home.copyOf(n); hour = hour.copyOf(n); weekend = weekend.copyOf(n)
    }

    companion object {
        /** [prev] of the first launch after an unlock. */
        internal const val UNLOCK = -1
        /** An unknown place is a place of its own: "somewhere without a name" says something too. */
        internal const val NO_PLACE = 0L
        private const val CAPACITY = 1024
        private const val DAY_MINUTES = 24 * 60
        /** 1970-01-01 was a Thursday: three days after a Monday. */
        private const val MONDAY_MINUTES = 3L * DAY_MINUTES
        private const val SESSION_MAX_MS = 24L * 60 * 60 * 1000
    }
}
