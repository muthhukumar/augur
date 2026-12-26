package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.HomeLaunch
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LaunchSource.DOCK
import com.muthukumar.augur.core.data.LaunchSource.PREDICTION_ROW
import com.muthukumar.augur.core.data.LaunchSource.SEARCH
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class LearnedTest {
    private val zone = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 12, 21)
    private fun at(day: Int, hour: Int) = monday.plusDays(day.toLong()).atTime(hour, 0).toInstant(zone).toEpochMilli()
    private fun launch(day: Int, source: LaunchSource, slot: Int? = null, rowSize: Int? = 5) = HomeLaunch(at(day, 9), source, slot, rowSize)

    @Test fun `an app counts as ready only when it was in front of you`() {
        val days = LearnedSource.ready(
            listOf(
                launch(0, PREDICTION_ROW, slot = 1), launch(0, PREDICTION_ROW, slot = 6), // the old second page
                launch(0, SEARCH), launch(0, DOCK, slot = 0),
                launch(2, PREDICTION_ROW, slot = 3, rowSize = null),
            ),
            monday, monday.plusDays(2), zone,
        )
        assertEquals(listOf(DayReady(monday, 1, 3), DayReady(monday.plusDays(1), 0, 0), DayReady(monday.plusDays(2), 1, 1)), days)
    }

    @Test fun `each hour of the week shows its most opened app`() {
        val week = LearnedSource.week(listOf(at(0, 9) to "mail", at(7, 9) to "chat", at(7, 9) + 1 to "chat", at(1, 9) to "maps"), zone)
        assertEquals(168, week.size)
        assertEquals(WeekHour(3, "chat"), week[9])
        assertEquals(WeekHour(1, "maps"), week[24 + 9])
        assertEquals(WeekHour(0, null), week[10])
    }
}
