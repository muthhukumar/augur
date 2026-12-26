package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class CallingTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    /** A Sunday. */
    private val sunday = LocalDate.of(2026, 12, 27)
    private fun at(day: LocalDate, hour: Int, minute: Int = 0, z: ZoneId = zone) =
        day.atTime(hour, minute).atZone(z).toInstant().toEpochMilli()

    private fun call(who: String, day: LocalDate, hour: Int, minute: Int = 0, out: Boolean = true, missed: Boolean = false, z: ZoneId = zone) =
        Call(who, at(day, hour, minute, z), out, missed)

    @Test fun `a mother who calls daily at 21_00 is due at 20_30 and 21_40 and not at 15_00`() {
        val calls = (1L..5L).map { call("amma", sunday.minusDays(it), 21, 0) }
        assertTrue(Calling.rank(calls, listOf("amma"), at(sunday, 20, 30), zone).single().due)
        assertTrue(Calling.rank(calls, listOf("amma"), at(sunday, 21, 40), zone).single().due)
        assertFalse(Calling.rank(calls, listOf("amma"), at(sunday, 15, 0), zone).single().due)
    }

    @Test fun `incoming only works and missed calls still count toward the habit`() {
        val incoming = (1L..3L).map { call("amma", sunday.minusDays(it), 21, 0, out = false, missed = false) }
        assertTrue(Calling.rank(incoming, listOf("amma"), at(sunday, 21, 0), zone).single().due)

        val missed = (1L..3L).map { call("amma", sunday.minusDays(it), 21, 0, out = false, missed = true) }
        assertTrue(Calling.rank(missed, listOf("amma"), at(sunday, 21, 0), zone).single().due)
    }

    @Test fun `several calls on one day count once and today does not build a habit`() {
        val oneDay = listOf(
            call("amma", sunday.minusDays(1), 20, 50),
            call("amma", sunday.minusDays(1), 21, 0),
            call("amma", sunday.minusDays(1), 21, 10),
        )
        assertFalse(Calling.rank(oneDay, listOf("amma"), at(sunday, 21, 0), zone).single().due)

        val withToday = listOf(
            call("amma", sunday.minusDays(2), 21, 0),
            call("amma", sunday.minusDays(1), 21, 0),
            call("amma", sunday, 20, 30),
        )
        assertFalse(Calling.rank(withToday, listOf("amma"), at(sunday, 21, 0), zone).single().due)
    }

    @Test fun `a Sunday-only call is due on Sunday and not on Monday`() {
        val calls = listOf(1L, 3L, 8L).map { call("appa", sunday.minusWeeks(it), 10, 0, out = false) }
        assertTrue(Calling.rank(calls, listOf("appa"), at(sunday, 10, 15), zone).single().due)
        assertFalse(Calling.rank(calls, listOf("appa"), at(sunday.plusDays(1), 10, 15), zone).single().due)

        val tooOld = listOf(1L, 3L, 9L).map { call("appa", sunday.minusWeeks(it), 10, 0, out = false) }
        assertFalse(Calling.rank(tooOld, listOf("appa"), at(sunday, 10, 15), zone).single().due)
    }

    @Test fun `about now works across midnight`() {
        val lateNight = (2L..4L).map { call("friend", sunday.minusDays(it), 23, 50) }
        assertTrue(Calling.rank(lateNight, listOf("friend"), at(sunday, 0, 10), zone).single().due)

        val tonight = (1L..2L).map { call("friend", sunday.minusDays(it + 1), 23, 50) } + call("friend", sunday.minusDays(1), 23, 50, missed = true)
        assertFalse(Calling.rank(tonight, listOf("friend"), at(sunday, 0, 10), zone).single().due, "a call twenty minutes ago is still tonight's")

        val afterMidnight = (1L..3L).map { call("friend", sunday.minusDays(it), 0, 10) }
        assertTrue(Calling.rank(afterMidnight, listOf("friend"), at(sunday, 23, 50), zone).single().due)
    }

    @Test fun `not due after talking in the last two hours`() {
        val habit = (1L..4L).map { call("amma", sunday.minusDays(it), 21, 0) }
        val justCalled = habit + call("amma", sunday, 19, 30, out = true, missed = false)
        assertFalse(Calling.rank(justCalled, listOf("amma"), at(sunday, 21, 0), zone).single().due)

        val longAgo = habit + call("amma", sunday, 18, 30, out = true, missed = false)
        assertTrue(Calling.rank(longAgo, listOf("amma"), at(sunday, 21, 0), zone).single().due)

        val justMissed = habit + call("amma", sunday, 20, 45, out = false, missed = true)
        assertTrue(Calling.rank(justMissed, listOf("amma"), at(sunday, 21, 0), zone).single().due)
    }

    @Test fun `missed call stays until answered and expires after 24 hours`() {
        val missedTs = at(sunday, 18, 0)
        val missedOnly = listOf(Call("amma", missedTs, out = false, missed = true))
        assertEquals(missedTs, Calling.rank(missedOnly, listOf("amma"), at(sunday, 19, 0), zone).single().missedTs)

        val calledBack = missedOnly + call("amma", sunday, 18, 30, out = true, missed = false)
        assertNull(Calling.rank(calledBack, listOf("amma"), at(sunday, 19, 0), zone).single().missedTs)

        val theyCalledAgain = missedOnly + call("amma", sunday, 18, 30, out = false, missed = false)
        assertNull(Calling.rank(theyCalledAgain, listOf("amma"), at(sunday, 19, 0), zone).single().missedTs)

        val twentyFiveHoursLater = at(sunday.plusDays(1), 19, 0)
        assertNull(Calling.rank(missedOnly, listOf("amma"), twentyFiveHoursLater, zone).single().missedTs)
    }

    @Test fun `missed sorts before due, due before score, ties keep chosen order, and nobody is lost`() {
        val calls = buildList {
            repeat(3) { add(call("due", sunday.minusDays(it + 1L), 21, 0)) }
            repeat(5) { add(call("busy", sunday.minusDays(it + 1L), 9, 0)) }
            add(call("missed", sunday, 20, 0, out = false, missed = true))
        }
        val ranked = Calling.rank(calls, listOf("quietA", "busy", "due", "quietB", "missed"), at(sunday, 21, 0), zone)
        assertEquals(listOf("missed", "due", "busy", "quietA", "quietB"), ranked.map { it.who })
        assertEquals(0.0, ranked.last().score)

        val dupes = Calling.rank(emptyList(), listOf("b", "a", "b", "c"), at(sunday, 21, 0), zone)
        assertEquals(listOf("b", "a", "c"), dupes.map { it.who })
    }

    @Test fun `habits follow local wall-clock time across DST changes`() {
        val ny = ZoneId.of("America/New_York")
        val afterFallBack = LocalDate.of(2026, 11, 3) // Fall back was Nov 1, 2026
        val calls = listOf(
            call("amma", LocalDate.of(2026, 10, 30), 21, 0, z = ny), // EDT
            call("amma", LocalDate.of(2026, 10, 31), 21, 0, z = ny), // EDT
            call("amma", LocalDate.of(2026, 11, 2), 21, 0, z = ny),  // EST
        )
        assertTrue(Calling.rank(calls, listOf("amma"), at(afterFallBack, 21, 0, z = ny), ny).single().due)
    }

    @Test fun `times finds a daily 21_00 habit despite noise`() {
        val calls = listOf(
            call("amma", sunday.minusDays(1), 20, 50),
            call("amma", sunday.minusDays(2), 21, 5, out = false),
            call("amma", sunday.minusDays(3), 21, 10, missed = true),
            call("amma", sunday.minusDays(4), 20, 55),
            call("amma", sunday.minusDays(5), 21, 0),
            call("amma", sunday.minusDays(6), 21, 2, out = false),
            call("amma", sunday.minusDays(7), 20, 58),
            call("amma", sunday.minusDays(8), 21, 4),
            call("amma", sunday.minusDays(1), 10, 15),
            call("amma", sunday.minusDays(3), 14, 30),
            call("amma", sunday, 9, 0),
        )
        assertEquals(TalkTime(21 * 60, null), Calling.times(calls, at(sunday, 12, 0), zone)["amma"])
    }

    @Test fun `times finds a Sunday-only call and omits habits too old`() {
        val calls = listOf(1L, 3L, 8L).map { call("appa", sunday.minusWeeks(it), 10, 0, out = false) }
        assertEquals(TalkTime(10 * 60, DayOfWeek.SUNDAY), Calling.times(calls, at(sunday, 12, 0), zone)["appa"])

        val tooOld = listOf(1L, 3L, 9L).map { call("appa", sunday.minusWeeks(it), 10, 0, out = false) }
        assertNull(Calling.times(tooOld, at(sunday, 12, 0), zone)["appa"])
    }

    @Test fun `times wraps across midnight with median 00_00`() {
        val calls = (1L..4L).map { call("friend", sunday.minusDays(it), 23, 50) } +
            (5L..8L).map { call("friend", sunday.minusDays(it), 0, 10) }
        assertEquals(TalkTime(0, null), Calling.times(calls, at(sunday, 12, 0), zone)["friend"])
    }

    @Test fun `times does not treat 6 of 14 days as daily and omits people without a habit`() {
        val sixDays = (1L..6L).map { call("amma", sunday.minusDays(it), 21, 0) }
        val today = listOf(call("amma", sunday, 21, 0))
        val random = listOf(call("stranger", sunday.minusDays(2), 11, 0), call("stranger", sunday.minusDays(5), 19, 0))
        assertEquals(emptyMap<String, TalkTime>(), Calling.times(sixDays + today + random, at(sunday, 22, 0), zone))
    }

    @Test fun `times prefers daily over weekly and picks the busiest weekday`() {
        val both = (1L..7L).map { call("amma", sunday.minusDays(it), 21, 0) } +
            (1L..5L).map { call("amma", sunday.minusWeeks(it), 10, 0) }
        val twoDays = (1L..3L).map { call("appa", sunday.minusWeeks(it), 10, 0) } +
            (0L..4L).map { call("appa", sunday.minusDays(4).minusWeeks(it), 18, 0) }
        val times = Calling.times(both + twoDays, at(sunday, 12, 0), zone)
        assertEquals(TalkTime(21 * 60, null), times["amma"])
        assertEquals(TalkTime(18 * 60, DayOfWeek.WEDNESDAY), times["appa"])
    }
}
