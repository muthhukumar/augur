package com.muthukumar.augur.core.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class LimitsTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 26)
    private val now = at(today, 12)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).toInstant(zone).toEpochMilli()

    @Test fun `an open at 03_59 belongs to yesterday and one at 04_00 to today`() {
        val lateLastNight = at(today, 3, 59)
        val start = at(today, 4)
        val app = Limits.appDays(listOf(lateLastNight, start), lateLastNight, now, zone)

        assertEquals(listOf(240), app.today)
        assertEquals(listOf(listOf(1679)), app.days)
    }

    @Test fun `past counts the days past the limit and the usual minute of open number most`() {
        val app = AppDays(
            today = emptyList(),
            days = listOf(
                listOf(540, 550, 560),
                listOf(540, 610, 660),
                listOf(600, 620),
                listOf(700),
                emptyList(),
            ),
        )

        assertEquals(Past(2, 580), app.past(2)) // two days, even
        assertEquals(Past(3, 540), app.past(1)) // three days, odd
        assertNull(app.past(3)) // the busiest day was at the limit, not past it
        assertNull(app.past(4))
    }

    @Test fun `a limit of 20 with 23 opens fills the tile and is 3 over`() {
        val over = Limit("maps", 20, 23)
        assertEquals(1f, over.part)
        assertEquals(3, over.over)

        val under = Limit("maps", 20, 5)
        assertEquals(0.25f, under.part)
        assertEquals(0, under.over)
    }

    @Test fun `days before the log began are left out and quiet days after it stay`() {
        val first = at(today.minusDays(3), 10)
        val app = Limits.appDays(listOf(first, at(today.minusDays(1), 11)), first, now, zone)

        assertEquals(listOf(listOf(600), emptyList(), listOf(660)), app.days)
        assertEquals(emptyList<Int>(), app.today)
    }

    @Test fun `a day with a clock change keeps each open in its 04_00 day`() {
        val ny = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 3, 8)
        fun atNy(date: LocalDate, hour: Int, minute: Int = 0): Long =
            date.atTime(hour, minute).atZone(ny).toInstant().toEpochMilli()

        val first = atNy(day.minusDays(1), 4)
        val opens = listOf(
            atNy(day.minusDays(1), 23),
            atNy(day, 3, 30),
            atNy(day, 4),
        )
        val app = Limits.appDays(opens, first, atNy(day, 12), ny)

        assertEquals(23 * 3_600_000L, Limits.dayStart(day, ny) - Limits.dayStart(day.minusDays(1), ny))
        assertEquals(listOf(240), app.today)
        assertEquals(listOf(listOf(1380, 1650)), app.days)
    }
}
