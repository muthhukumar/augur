package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class HabitTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 21)
    private var nextId = 0L

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Long =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun UsageLog.open(day: LocalDate, hour: Int, minute: Int = 0, pkg: String = "app", key: String = pkg) {
        add(Use(nextId++, at(day, hour, minute), key, pkg, nextId, null, true))
    }

    /** A daily 19:42 app and one mail at 11:00, on each of the [days] finished days. */
    private fun daily(days: Int, target: Int = days): UsageLog = UsageLog(zone).apply {
        for (back in days downTo 1) {
            val day = today.minusDays(back.toLong())
            open(day, 11, 0, pkg = "mail")
            if (back <= target) open(day, 19, 42, pkg = "pay")
        }
    }

    @Test fun `a daily 19_42 app is found at 19_30 and 20_00 and not at 15_00`() {
        val log = daily(10)
        assertEquals(Habit("pay", 10, 10), Habits.now(log, at(today, 19, 30), zone))
        assertEquals(Habit("pay", 10, 10), Habits.now(log, at(today, 20, 0), zone))
        assertNull(Habits.now(log, at(today, 15, 0), zone))
    }

    @Test fun `an app opened 60 times spread over every day is never one`() {
        val log = UsageLog(zone)
        for (back in 10 downTo 1) {
            val day = today.minusDays(back.toLong())
            for (hour in listOf(8, 10, 12, 14, 16)) log.open(day, hour, 0, pkg = "busy")
            log.open(day, 19, 42, pkg = "busy")
        }
        assertEquals(60, log.size)
        assertNull(Habits.now(log, at(today, 19, 30), zone))
    }

    @Test fun `already opened 10 minutes ago is not offered`() {
        val log = daily(10).apply { open(today, 19, 20, pkg = "pay") }
        assertNull(Habits.now(log, at(today, 19, 30), zone))
    }

    /** [days] days with mail every hour and paying at 19:42, and again [waits] minutes later (null: only once), oldest day first. It is due today. */
    private fun payments(days: Int, waits: (Int) -> Int?): UsageLog = UsageLog(zone).apply {
        for (i in 0 until days) {
            val day = today.minusDays((days - i).toLong())
            for (hour in 8..17) open(day, hour, 0, pkg = "mail")
            open(day, 19, 42, pkg = "pay")
            waits(i)?.let { open(day, 19, 42 + it, pkg = "pay") }
        }
        assertEquals(Habit("pay", days, days), Habits.now(this, at(today, 19, 39), zone))
    }

    @Test fun `an app he usually comes back to stays for as long as that takes, after every open`() {
        val log = payments(10) { if (it < 7) 4 else null }.apply { open(today, 19, 40, pkg = "pay") }
        assertEquals(Habit("pay", 10, 10), Habits.now(log, at(today, 19, 43), zone))
        assertNull(Habits.now(log, at(today, 19, 45), zone))
        log.open(today, 19, 43, pkg = "pay")
        assertEquals(Habit("pay", 10, 10), Habits.now(log, at(today, 19, 46), zone))
        assertNull(Habits.now(log, at(today, 19, 48), zone))
    }

    @Test fun `an app he opens once, or comes back to on fewer than half of the days, goes at once`() {
        for (log in listOf(payments(10) { null }, payments(10) { if (it < 4) 4 else null })) {
            log.open(today, 19, 40, pkg = "pay")
            assertNull(Habits.now(log, at(today, 19, 41), zone))
        }
    }

    @Test fun `one evening he came back late does not keep it longer`() {
        val log = payments(20) { if (it == 5) 17 else 2 }.apply { open(today, 19, 40, pkg = "pay") }
        assertEquals(Habit("pay", 20, 20), Habits.now(log, at(today, 19, 41), zone))
        assertNull(Habits.now(log, at(today, 19, 43), zone))
    }

    @Test fun `one open logged twice is not coming back`() {
        val log = payments(10) { null }
        for (back in 10 downTo 1) log.add(Use(nextId++, at(today.minusDays(back.toLong()), 19, 42) + 35, "pay", "pay", nextId, null, true))
        assertEquals(Habit("pay", 10, 10), Habits.now(log, at(today, 19, 39), zone))
        log.open(today, 19, 40, pkg = "pay")
        assertNull(Habits.now(log, at(today, 19, 40) + 10, zone))
    }

    @Test fun `fewer than 7 finished days is null`() {
        assertNull(Habits.now(daily(6), at(today, 19, 30), zone))
    }

    @Test fun `works for a habit at 00_30 across midnight`() {
        val log = UsageLog(zone)
        // The 10 finished days of the habit day that began on the 20th are the 10th to the 19th.
        for (back in 11 downTo 2) {
            val day = today.minusDays(back.toLong())
            log.open(day, 11, 0, pkg = "mail")
            log.open(day.plusDays(1), 0, 30, pkg = "pay")
        }
        // 00:30 on the 21st is still the habit day of the 20th.
        assertEquals(Habit("pay", 10, 10), Habits.now(log, at(today, 0, 30), zone))
    }

    @Test fun `16 of 28 days is not enough, 17 is`() {
        assertNull(Habits.now(daily(28, target = 16), at(today, 19, 30), zone))
        assertEquals(Habit("pay", 17, 28), Habits.now(daily(28, target = 17), at(today, 19, 30), zone))
    }
}
