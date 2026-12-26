package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.SettingsStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** His own limit for an app: [opens] of [most] so far today. */
data class Limit(val pkg: String, val most: Int, val opens: Int) {
    /** How far the tile is filled, 0 to 1. */
    val part: Float get() = (opens.toFloat() / most).coerceIn(0f, 1f)
    /** How many opens past the limit; 0 up to it. */
    val over: Int get() = (opens - most).coerceAtLeast(0)
}

/** An app's last days: for each open, the minute of its day, counted from midnight (an open at 01:30 is 1530, because the day started at 04:00). [days] are the [DAYS] finished days, oldest first; days before the log began are left out. */
data class AppDays(val today: List<Int>, val days: List<List<Int>>) {
    /** On how many of [days] he went past [most], and the usual minute (median) at which open number [most] happened on those days. Null when he never did. */
    fun past(most: Int): Past? {
        require(most > 0) { "most $most" }
        val minutes = days.filter { it.size > most }.map { it[most - 1] }.sorted()
        if (minutes.isEmpty()) return null
        val mid = minutes.size / 2
        val minute = if (minutes.size % 2 == 1) minutes[mid] else ((minutes[mid - 1] + minutes[mid]) / 2.0).roundToInt()
        return Past(minutes.size, minute)
    }
}

data class Past(val days: Int, val minute: Int)

@Singleton
class Limits @Inject constructor(
    private val settings: SettingsStore,
    private val log: LogDao,
    private val zone: ZoneId,
) {
    /** Every app with a limit, by package. [now] ticks while home is up; new opens and changed limits come through by themselves. */
    fun today(now: Flow<Long>): Flow<Map<String, Limit>> =
        combine(settings.data.map { it.dailyLimitsMap }.distinctUntilChanged(), opensToday(now)) { limits, opens ->
            buildMap {
                for ((pkg, most) in limits) if (most > 0) put(pkg, Limit(pkg, most, opens[pkg] ?: 0))
            }
        }

    suspend fun days(pkg: String, now: Long): AppDays {
        val today = dayOf(now, zone)
        val firstTs = log.firstLaunchTs() ?: return AppDays(emptyList(), emptyList())
        val firstDay = dayOf(firstTs, zone)
        val earliest = today.minusDays(DAYS.toLong())
        val fromDay = if (firstDay.isAfter(earliest)) firstDay else earliest
        val from = dayStart(if (fromDay.isBefore(today)) fromDay else today, zone)
        val to = dayStart(today.plusDays(1), zone)
        return appDays(log.launchTimesOf(pkg, from, to), firstTs, now, zone)
    }

    /** Null takes the limit away. */
    suspend fun set(pkg: String, most: Int?) {
        if (most != null) require(most > 0) { "limit $most" }
        settings.updateData { s ->
            val b = s.toBuilder()
            if (most == null) b.removeDailyLimits(pkg) else b.putDailyLimits(pkg, most)
            b.build()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun opensToday(now: Flow<Long>): Flow<Map<String, Int>> =
        now.map { dayOf(it, zone) }.distinctUntilChanged().flatMapLatest { day ->
            log.dailyOpens(dayStart(day, zone), dayStart(day.plusDays(1), zone)).map { rows -> rows.associate { it.pkg to it.opens } }
        }

    companion object {
        const val DAYS = 14
        const val DAY_STARTS_AT = 4

        /** The day [ts] belongs to; times before [DAY_STARTS_AT] still count for the day before. */
        internal fun dayOf(ts: Long, zone: ZoneId): LocalDate {
            val at = Instant.ofEpochMilli(ts).atZone(zone)
            return if (at.hour < DAY_STARTS_AT) at.toLocalDate().minusDays(1) else at.toLocalDate()
        }

        /** When [day] starts, at [DAY_STARTS_AT] in [zone]. */
        internal fun dayStart(day: LocalDate, zone: ZoneId): Long =
            day.atTime(DAY_STARTS_AT, 0).atZone(zone).toInstant().toEpochMilli()

        /** The minute of its day [ts] happened at, counted from midnight; after midnight adds a day. */
        internal fun minuteOf(ts: Long, zone: ZoneId): Int {
            val at = Instant.ofEpochMilli(ts).atZone(zone)
            val minutes = at.hour * 60 + at.minute
            return if (minutes < DAY_STARTS_AT * 60) minutes + 24 * 60 else minutes
        }

        internal fun appDays(opens: List<Long>, firstTs: Long?, now: Long, zone: ZoneId): AppDays {
            val today = dayOf(now, zone)
            if (firstTs == null) return AppDays(emptyList(), emptyList())
            val firstDay = dayOf(firstTs, zone)
            val earliest = today.minusDays(DAYS.toLong())
            val firstFinished = if (firstDay.isAfter(earliest)) firstDay else earliest
            val byDay = opens.groupBy { dayOf(it, zone) }
            val days = generateSequence(firstFinished) { it.plusDays(1) }
                .takeWhile { it.isBefore(today) }
                .map { day -> byDay[day].orEmpty().map { minuteOf(it, zone) } }
                .toList()
            return AppDays(byDay[today].orEmpty().map { minuteOf(it, zone) }, days)
        }
    }
}
