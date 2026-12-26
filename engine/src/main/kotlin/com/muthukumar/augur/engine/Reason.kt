package com.muthukumar.augur.engine

import kotlin.math.roundToInt

/** Why a candidate was suggested: one signal's evidence, rendered to one line by [render]. */
sealed interface Reason {
    /** Opened [agoMs] ago. */
    data class Recent(val agoMs: Long) : Reason

    /** [recentOpens] = the decayed count (recent opens, older ones weighted down). */
    data class Frequent(val recentOpens: Double) : Reason

    /** Opened [times] in the last few hours. */
    data class Lately(val times: Int) : Reason

    /** First opened [agoMs] ago. */
    data class New(val agoMs: Long) : Reason

    /** [hits] of its [opens] opens from home came within an hour of [hour] (0–23), on weekends or on weekdays. */
    data class AtTime(val weekend: Boolean, val hour: Int, val hits: Int, val opens: Int) : Reason

    /** [hits] of its [opens] opens from home were at this place. */
    data class AtPlace(val placeId: Long, val hits: Int, val opens: Int) : Reason

    /** Opened [times] of its [total] times after [prev] (a package, or [Features.UNLOCK]). */
    data class After(val prev: String, val times: Double, val total: Double) : Reason

    /** Quick actions and widgets: the context feature that stands out most; [hits] of its [opens] uses had it. */
    data class Feature(val family: Family, val value: String, val hits: Double, val opens: Double) : Reason
}

private val DAYS = listOf("Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays", "Sundays")

/**
 * The one-line "Why this?" text. [label] turns a package into its app name; [placeName] names a
 * place id ("Office"), or null for an unnamed place. A [widget]'s evidence is uses (taps, pins,
 * looks), not opens.
 */
fun Reason.render(label: (String) -> String, placeName: (Long) -> String?, widget: Boolean = false, tile: Boolean = false): String {
    val used = widget || tile
    return when (this) {
        is Reason.Recent -> "${if (used) "Used" else "Opened"} ${ago(agoMs)}"
        is Reason.Frequent -> when {
            widget -> "Your most-used widget lately"
            tile -> "One of your most-used actions lately"
            else -> "One of your most-opened apps lately"
        }
        is Reason.Lately -> "Opened $times times in the last few hours"
        is Reason.New -> "New: first opened ${ago(agoMs)}"
        is Reason.AtTime -> "${if (weekend) "Weekends" else "Weekdays"} around %02d:00 · $hits of your $opens opens".format(hour)
        is Reason.AtPlace -> "${placeName(placeId)?.let { "At $it" } ?: "At this place"} · $hits of your $opens opens"
        is Reason.After -> when {
            prev == Features.UNLOCK -> if (tile) "Often used right after unlocking" else "Often opened right after unlocking"
            else -> "Often ${if (tile) "used" else "opened"} after ${label(prev)}"
        }
        is Reason.Feature -> "${phrase(label, placeName)} · ${hits.roundToInt()} of your ${opens.roundToInt()} ${if (used) "uses" else "opens"}"
    }
}

private fun Reason.Feature.phrase(label: (String) -> String, placeName: (Long) -> String?): String = when (family) {
    Family.HOUR -> value.toInt().let { how -> "${DAYS[how / 24]} ${how % 24}–${(how % 24) + 1}" }
    Family.WEEKEND -> if (value == "1") "Weekends" else "Weekdays"
    Family.PLACE -> value.toLongOrNull()?.let { placeName(it) }?.let { "At $it" } ?: "At this place"
    Family.MOTION -> when (value) {
        "VEHICLE" -> "In a vehicle"
        "WALKING" -> "While walking"
        "RUNNING" -> "While running"
        "BICYCLE" -> "On a bike"
        else -> "While still"
    }
    Family.HEADPHONES -> "With headphones in"
    Family.CHARGING -> "While charging"
    Family.PREV -> if (value == Features.UNLOCK) "Right after unlocking" else "After ${label(value)}"
}

private fun ago(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 48 * 60 -> "${min / 60} h ago"
        else -> "${min / (24 * 60)} days ago"
    }
}
