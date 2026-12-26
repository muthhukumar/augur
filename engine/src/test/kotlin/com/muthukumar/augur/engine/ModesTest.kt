package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/** ModeDetector. */
class ModesTest {
    private val zone = ZoneOffset.UTC
    private val min = 60_000L
    private val day = 24 * 60 * min

    /** 2026-11-02 is a Monday. */
    private fun at(d: Int, hour: Int, minute: Int = 0): Long = LocalDateTime.of(2026, 11, 2, hour, minute).toInstant(zone).toEpochMilli() + d * day

    private fun sessions(weeks: Int, days: List<Int>, hour: Int, place: Long?, motion: String = "STILL", apps: (week: Int) -> List<String>): Pair<List<ModeSession>, List<ModeLaunch>> {
        val s = ArrayList<ModeSession>()
        val l = ArrayList<ModeLaunch>()
        var id = 1L
        for (w in 0 until weeks) for (d in days) {
            val ts = at(w * 7 + d, hour, 15)
            s += ModeSession(id, ts, HourOfWeek.of(ts, zone), place, motion)
            apps(w).forEach { l += ModeLaunch(id, it) }
            id++
        }
        return s to l
    }

    @Test
    fun `a routine on 3+ days a week for 3 weeks with a stable top 4 becomes a mode`() {
        val (s, l) = sessions(3, listOf(0, 1, 2, 3), 9, place = 2L) { listOf("mail", "calendar", "chat", "docs") }
        val now = at(21, 12) // Monday of week 4
        val d = ModeDetector(zone).detect(s, l, now)
        val m = d.qualifying.single()
        assertEquals(Signature(4, 2L, "STILL"), m.signature)
        assertEquals(DaysKind.WEEKDAYS, m.days)
        assertEquals(listOf(4, 4, 4), m.daysPerWeek)
        assertEquals("08–10", m.signature.hours())
        assertEquals(m.signature, Signature.parse(m.signature.encode()))
        assertEquals(7L, ModeDetector.match(HourOfWeek.of(at(22, 9), zone), 2L, "STILL", listOf(7L to m.signature)))
        assertNull(ModeDetector.match(HourOfWeek.of(at(22, 9), zone), 3L, "STILL", listOf(7L to m.signature)))
    }

    @Test
    fun `too few days, an unstable top 4, too little history or no context signal propose nothing`() {
        val now = at(21, 12)
        val twoDays = sessions(3, listOf(0, 1), 9, place = 2L) { listOf("mail") }
        assertTrue(ModeDetector(zone).detect(twoDays.first, twoDays.second, now).qualifying.isEmpty())

        val drifting = sessions(3, listOf(0, 1, 2), 9, place = 2L) { w -> listOf("a$w", "b$w", "c", "d") } // Jaccard 2/6
        val d = ModeDetector(zone).detect(drifting.first, drifting.second, now)
        assertTrue(d.qualifying.isEmpty())
        assertTrue(d.candidates.single().reason.startsWith("Top 4 changed"), d.candidates.single().reason)

        val short = sessions(2, listOf(0, 1, 2), 9, place = 2L) { listOf("mail") }
        val early = ModeDetector(zone).detect(short.first.map { it.copy(ts = it.ts + 7 * day, hourOfWeek = it.hourOfWeek) }, short.second, now)
        assertEquals(2, early.completeWeeks)
        assertTrue(early.summary.startsWith("Needs 3 complete weeks"))

        val vague = sessions(3, listOf(0, 1, 2, 3), 22, place = null) { listOf("reader") }
        assertTrue(ModeDetector(zone).detect(vague.first, vague.second, now).candidates.isEmpty())
        // No place, but in a vehicle: that's a commute.
        val commute = sessions(3, listOf(0, 1, 2, 3), 18, place = null, motion = "VEHICLE") { listOf("maps", "music") }
        assertNotNull(ModeDetector(zone).detect(commute.first, commute.second, now).qualifying.singleOrNull())
        assertFalse(ModeDetector.jaccard(emptyList(), emptyList()) >= ModeDetector.MIN_JACCARD)
    }
}

/** Launcher step 2: the row has 0–6 slots from the home layout. */
class RowSizeTest {
    private val ranked = (1..20).map { Ranked(Cand("app%02d".format(it)), 0.5 / it, null) }

    @Test fun `six slots fill six and the second page has the next six`() {
        val row = RowRanker(RowConfig(slots = 6)).rank(ranked, Filters())
        assertEquals((1..6).map { "app%02d".format(it) }, row.keys)
        assertEquals((7..12).map { "app%02d".format(it) }, row.more.map { it.cand.key })
        assertEquals((7..12).toList(), row.more.map { it.slot })
    }

    @Test fun `a row of zero shows nothing`() {
        val none = RowRanker(RowConfig(slots = 0)).rank(ranked, Filters(), previous = listOf("app03"))
        assertTrue(none.slots.isEmpty())
        assertTrue(none.more.isEmpty())
    }
}
