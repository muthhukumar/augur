package com.muthukumar.augur.feature.settings

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
private val DATE = DateTimeFormatter.ofPattern("d MMMM")
private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM")
private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE d MMM")

internal fun Long.on(zone: ZoneId): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

/** "14:31". */
internal fun clockWords(ts: Long, zone: ZoneId): String = CLOCK.format(Instant.ofEpochMilli(ts).atZone(zone))

/** "21 December". */
internal fun dateWords(ts: Long, zone: ZoneId): String = DATE.format(ts.on(zone))

/** "Tuesday 22 December". */
internal fun dayWords(day: LocalDate): String = DAY.format(day)

/** "14:31" today, "Tue 22 Dec, 14:31" before that. */
internal fun momentWords(ts: Long, now: Long, zone: ZoneId): String =
    if (ts.on(zone) == now.on(zone)) clockWords(ts, zone) else "${SHORT_DAY.format(ts.on(zone))}, ${clockWords(ts, zone)}"

/** "Tuesday 19:00", for an hour of the week counted from Monday 00:00. */
internal fun hourWords(hour: Int): String =
    "%s %02d:00".format(DayOfWeek.of(hour / 24 + 1).getDisplayName(TextStyle.FULL, Locale.getDefault()), hour % 24)

/** "1 launch", "1,483 launches". */
internal fun countWords(n: Int, one: String, many: String = one + "s"): String = "%,d %s".format(n, if (n == 1) one else many)

/** "14 MB", "840 KB". */
internal fun sizeWords(bytes: Long): String = if (bytes >= 1_000_000) "%.0f MB".format(bytes / 1e6) else "${bytes / 1000} KB"

internal fun retentionWords(days: Int): String = when (days) {
    0 -> "Forever"
    365 -> "1 year"
    180 -> "6 months"
    else -> "$days days"
}
