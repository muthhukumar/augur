package com.muthukumar.augur.feature.settings

import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.IngestResult
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LaunchWithContext
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.Place
import java.time.Instant
import java.time.ZoneId

/** How reading the phone's usage went. */
sealed interface UsageRead {
    /** Everything up to [upTo] is in the log already; 0 when nothing is. */
    data class Reading(val upTo: Long) : UsageRead
    data class Done(val at: Long, val result: IngestResult) : UsageRead
    data class Failed(val why: String) : UsageRead
    data object NotAllowed : UsageRead
}

/** A stretch nothing was recorded in. [end] is null while nothing has come after it. */
data class LogGap(val start: Long, val end: Long?)

/** One of today's launches. [app] is null once it is gone from the phone. */
data class LogRow(val id: Long, val time: String, val label: String, val app: AppEntry?, val detail: String)

data class LogState(
    val rows: List<LogRow>,
    /** Launches in each hour of today. */
    val hours: List<Int>,
    val gaps: List<LogGap>,
    val place: String,
    val motion: String,
    val notifications: Int,
)

internal fun readWords(read: UsageRead.Done): String {
    val r = read.result
    return when {
        r.launches == 0 && r.inserted == 0 -> "Nothing new since last time"
        else -> "Found ${countWords(r.launches, "launch", "launches")} and ${countWords(r.inserted, "event")}"
    }
}

internal fun gapWords(gap: LogGap, now: Long, zone: ZoneId): String = when {
    gap.end == null -> "From ${momentWords(gap.start, now, zone)}"
    gap.start.on(zone) == gap.end.on(zone) -> "${momentWords(gap.start, now, zone)} to ${clockWords(gap.end, zone)}"
    else -> "${momentWords(gap.start, now, zone)} to ${momentWords(gap.end, now, zone)}"
}

internal fun motionWords(motion: Motion): String = when (motion) {
    Motion.STILL -> "Still"
    Motion.WALKING -> "Walking"
    Motion.RUNNING -> "Running"
    Motion.BICYCLE -> "Cycling"
    Motion.VEHICLE -> "In a vehicle"
    Motion.UNKNOWN -> "Not known"
}

/** Where it was opened, and what was known of the moment. What wasn't known is left out. */
internal fun launchWords(l: LaunchWithContext, place: (Long) -> String, app: (String) -> String): String = buildList {
    add(sourceWords(l.source))
    l.placeId?.let { add("at ${place(it)}") }
    if (l.motion != Motion.UNKNOWN) add(motionWords(l.motion).lowercase())
    if (l.headphones) add("headphones on")
    if (l.charging) add("charging")
    add(l.prevPkg?.let { "after ${app(it)}" } ?: "first after the screen came on")
}.joinToString(" · ")

private fun sourceWords(source: LaunchSource): String = when (source) {
    LaunchSource.PREDICTION_ROW -> "From the suggested apps"
    LaunchSource.DOCK -> "From the dock"
    LaunchSource.SEARCH -> "From search"
    LaunchSource.APP_LIST -> "From the app list"
    LaunchSource.WIDGET -> "From a widget"
    LaunchSource.NOTIFICATION -> "From a notification"
    LaunchSource.ONGOING -> "Back to what was going on"
    LaunchSource.OTHER -> "From outside home"
    LaunchSource.CLIP, LaunchSource.PEEK -> "From home"
}

internal fun hoursOf(times: List<Long>, zone: ZoneId): List<Int> =
    IntArray(24).also { h -> times.forEach { h[Instant.ofEpochMilli(it).atZone(zone).hour]++ } }.toList()

internal fun placeName(place: Place): String = place.name ?: "Unnamed place"

/** The same inside a sentence. */
internal fun placeInWords(place: Place?): String = place?.name ?: "an unnamed place"
