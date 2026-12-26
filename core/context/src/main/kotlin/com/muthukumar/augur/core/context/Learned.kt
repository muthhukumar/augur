package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.HomeLaunch
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.engine.Clue
import com.muthukumar.augur.engine.Moment
import com.muthukumar.augur.eval.ReplayHarness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** One day of looking for apps on home: how many were already in the row, of how many you looked for. */
data class DayReady(val date: LocalDate, val ready: Int, val wanted: Int)

/** An hour of the week: how often you opened something in it, and the app you opened most ([pkg], null when nothing). */
data class WeekHour(val opens: Int, val pkg: String?)

/** What Augur learned, for its page in Settings. */
data class Learned(
    /** The last 4 weeks, oldest first, days without a launch from home included. */
    val days: List<DayReady>,
    /** The 168 hours of the week from Monday 00:00, over the last 8 weeks. */
    val week: List<WeekHour>,
    /** What pointed at the app you opened, over the last [clueLaunches] you looked for; the shares add up to 1. */
    val clues: Map<Clue, Double>,
    val clueLaunches: Int,
    val launches: Int,
    val since: Long?,
)

class LearnedSource @Inject constructor(
    private val db: AugurDatabase,
    private val inputs: ReplayInputs,
    private val models: ModelStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    suspend fun load(): Learned = withContext(Dispatchers.Default) {
        val now = clock.millis()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val from = today.minusDays(DAYS - 1L)
        val data = inputs.load()
        val lately = data.launches.filter { it.wanted }.takeLast(CLUE_LAUNCHES).firstOrNull()?.ts ?: now
        val choices = ReplayHarness(zone).points(data, lately, now).map { it.toChoice() }
        Learned(
            days = ready(db.logDao().homeLaunchesSince(from.atStartOfDay(zone).toInstant().toEpochMilli()), from, today, zone),
            week = week(data.launches.filter { it.ts >= now - Moment.WINDOW_MS }.map { it.ts to it.pkg }, zone),
            clues = models.latest().credit(choices),
            clueLaunches = choices.size,
            launches = data.launches.size,
            since = data.launches.firstOrNull()?.ts,
        )
    }

    companion object {
        const val DAYS = 28
        private const val CLUE_LAUNCHES = 300
        private val LOOKED_FOR = setOf(LaunchSource.PREDICTION_ROW, LaunchSource.SEARCH, LaunchSource.APP_LIST)

        /**
         * Per day, the apps you looked for on home (in the row, or by searching) and how many were already
         * there when you looked. The dock doesn't count: the row never offers a docked app.
         */
        internal fun ready(launches: List<HomeLaunch>, from: LocalDate, to: LocalDate, zone: ZoneId): List<DayReady> {
            val byDay = launches.filter { it.source in LOOKED_FOR }.groupBy { Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate() }
            return generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { day ->
                val wanted = byDay[day].orEmpty()
                // The older row had a second page: an app on it wasn't in front of you.
                DayReady(day, wanted.count { it.source == LaunchSource.PREDICTION_ROW && (it.slot ?: 1) <= (it.rowSize ?: Int.MAX_VALUE) }, wanted.size)
            }.toList()
        }

        /** [opens] are (ts, package). A tie goes to the app that sorts first, so the picture doesn't flicker. */
        internal fun week(opens: List<Pair<Long, String>>, zone: ZoneId): List<WeekHour> {
            val byHour = opens.groupBy({ HourOfWeek.of(it.first, zone) }, { it.second })
            return List(7 * 24) { h ->
                val pkgs = byHour[h].orEmpty()
                val top = pkgs.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).firstOrNull()
                WeekHour(pkgs.size, top?.key)
            }
        }
    }
}
