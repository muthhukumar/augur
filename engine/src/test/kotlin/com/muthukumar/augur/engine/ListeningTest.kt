package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class ListeningTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    /** A Monday. */
    private val monday = LocalDate.of(2026, 12, 21)
    private val office = 3L
    private fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun listen(day: LocalDate, hour: Int, place: Long? = office, minutes: Long = 30, pkg: String = "music") =
        at(day, hour).let { Listen(pkg, it, it + minutes * 60_000, place) }

    /** The phone in use at 11:00 at the office on each of the last [days] weekdays. */
    private fun log(days: Int, vararg opens: Pair<LocalDate, String>) = UsageLog(zone).apply {
        val used = generateSequence(monday.minusDays(1)) { it.minusDays(1) }.filter { it.dayOfWeek.value < 6 }.take(days).map { it to "mail" }
        (used + opens).forEachIndexed { i, (day, app) -> add(Use(i.toLong(), at(day, 11), app, app, i.toLong(), office, true)) }
    }

    private fun usual(listens: List<Listen>, log: UsageLog, now: Long = at(monday, 11), place: Long? = office, players: Set<String> = emptySet()) =
        Listening.usual(listens, players, log, now, place, zone)

    private val fridays = listOf(monday.minusDays(3), monday.minusDays(4), monday.minusDays(5))

    @Test fun `three of the last eight weekdays at this time and place is a habit`() {
        assertEquals(Usual("music", 3, 8, weekend = false, named = true), usual(fridays.map { listen(it, 11) }, log(8)))
        assertNull(usual(fridays.map { listen(it, 11) }, log(12)), "3 of 12 is chance")
        assertNull(usual(fridays.take(2).map { listen(it, 11) }, log(2)), "two days are not a habit yet")
    }

    @Test fun `another time, place or kind of day is not this one`() {
        val listens = fridays.map { listen(it, 11) }
        assertNull(usual(listens, log(8), now = at(monday, 16)))
        assertNull(usual(listens, log(8), place = 9))
        assertNull(usual(listens, log(8), now = at(monday.plusDays(5), 11)))
    }

    @Test fun `music that started long before still counts while it plays`() {
        assertEquals(3, usual(fridays.map { listen(it, 8, minutes = 200) }, log(8))?.days)
    }

    @Test fun `it isn't offered again right after listening`() {
        val listens = fridays.map { listen(it, 11) }
        assertNull(usual(listens + listen(monday, 10), log(8)))
        assertEquals(3, usual(listens + listen(monday, 7), log(8))?.days)
    }

    @Test fun `opening a music app counts until playing is on record, and the app you play most is offered`() {
        val opens = fridays.map { it to "music" }.toTypedArray()
        assertEquals("music", usual(emptyList(), log(8, *opens), players = setOf("music"))?.pkg)
        assertNull(usual(emptyList(), log(8, *opens)), "without knowing which apps play music there is nothing to go by")
        assertEquals("podcasts", usual(fridays.map { listen(it, 11, pkg = "podcasts") }, log(8, opens[0]), players = setOf("music"))?.pkg)
    }
}
