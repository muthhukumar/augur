package com.muthukumar.augur.core.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/** `dayOfWeek * 24 + hour` in the local zone, Monday 00:00 = 0, Sunday 23:00 = 167. */
object HourOfWeek {
    fun of(ts: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(ts).atZone(zone)
        return (t.dayOfWeek.value - 1) * 24 + t.hour
    }

    fun isWeekend(ts: Long, zone: ZoneId): Boolean =
        Instant.ofEpochMilli(ts).atZone(zone).dayOfWeek.let { it == DayOfWeek.SATURDAY || it == DayOfWeek.SUNDAY }
}
