package com.muthukumar.augur.feature.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

class AppTimeTest {
    private val now = 1_000 * DAY_MS
    private val hour = 3_600_000L

    @Test fun `time is averaged over the days Android has a record of`() {
        val week = listOf(AppTime("mail", now - 7 * DAY_MS, 14 * hour), AppTime("mail", now - 3 * DAY_MS, 7 * hour), AppTime("maps", now - 3 * DAY_MS, 7 * hour))
        assertEquals(mapOf("mail" to 3 * hour, "maps" to hour), msADay(week, now))
    }

    @Test fun `a phone set up an hour ago counts as one day`() =
        assertEquals(mapOf("mail" to hour), msADay(listOf(AppTime("mail", now - hour, hour), AppTime("maps", now - hour, 0)), now))

    @Test fun `time a day reads as a person would say it`() {
        fun words(minutes: Double) = timeADay((minutes * 60_000).toLong())
        assertEquals("Not used in the last 30 days", words(0.0))
        assertEquals("Under a minute a day", words(.3))
        assertEquals("45 min a day", words(45.0))
        assertEquals("1 h a day", words(59.8))
        assertEquals("1 h 20 min a day", words(80.0))
        assertEquals("2 h a day", words(119.8))
        assertEquals("3 h a day", words(170.0))
    }
}
