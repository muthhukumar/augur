package com.muthukumar.augur.feature.onboarding

import com.muthukumar.augur.core.context.AppEntry
import kotlin.math.roundToInt

/** One app's time in front in one of the periods Android keeps, which began at [fromTs]. */
internal data class AppTime(val pkg: String, val fromTs: Long, val ms: Long)

/**
 * Each app's time in front per day. The days are the ones Android has a record of, so a phone set up a
 * week ago isn't averaged over a month.
 */
internal fun msADay(times: List<AppTime>, now: Long): Map<String, Long> {
    val from = times.minOfOrNull { it.fromTs } ?: return emptyMap()
    val days = ((now - from).toDouble() / DAY_MS).coerceAtLeast(1.0)
    return times.groupBy { it.pkg }
        .mapValues { (_, own) -> (own.sumOf { it.ms } / days).toLong() }
        .filterValues { it > 0 }
}

/** "3 h a day", "1 h 20 min a day", "45 min a day". */
internal fun timeADay(ms: Long): String {
    val minutes = (ms / 60_000.0).roundToInt()
    return when {
        ms <= 0 -> "Not used in the last 30 days"
        minutes < 1 -> "Under a minute a day"
        minutes < 60 -> "$minutes min a day"
        minutes >= 120 -> "${(minutes / 60.0).roundToInt()} h a day"
        minutes == 60 -> "1 h a day"
        else -> "1 h ${minutes - 60} min a day"
    }
}

/** The dock being picked: its places left to right (null = empty), and the [apps] to pick from, most used first. */
data class DockSetup(val slots: List<AppEntry?>, val apps: List<AppEntry>, val msADay: Map<String, Long>) {
    /** Puts [app] in [slot]; it leaves the place it had, and null empties the slot. */
    fun with(slot: Int, app: AppEntry?): DockSetup =
        copy(slots = slots.mapIndexed { i, a -> if (i == slot) app else a.takeIf { app == null || it?.pkg != app.pkg } })
}

/** The first read of the phone's usage, once Augur is the home app. */
sealed interface FirstRead {
    data object Reading : FirstRead

    /** [apps] were used, [most] of them the most. [openings] is null until the log of when they were opened is read. */
    data class Found(val apps: Int, val most: List<AppEntry>, val msADay: Map<String, Long>, val openings: Int?) : FirstRead

    data object Failed : FirstRead
}

internal const val DAY_MS = 24L * 60 * 60 * 1000
