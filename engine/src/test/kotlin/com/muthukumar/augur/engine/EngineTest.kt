package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.exp

class EngineTest {
    private val zone = ZoneOffset.UTC

    /** 2026-11-02 is a Monday. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 11, 2 + day, hour, minute).toInstant(zone).toEpochMilli()

    private fun ctx(ts: Long, prev: String? = null, place: Long? = null, motion: String = "STILL") = Ctx(
        ts = ts,
        hourOfWeek = HourOfWeek.of(ts, zone),
        isWeekend = HourOfWeek.isWeekend(ts, zone),
        placeId = place,
        motion = motion,
        headphones = false,
        charging = false,
        prevPkg = prev,
    )

    private val apps = listOf("a", "b", "c", "d", "e", "f").map { Cand(it) }

    @Test
    fun `L2 ranks A first at 09 00 Tuesday after 10 weekday-morning launches`() {
        val engine = Engine()
        // Two weeks: A at 09:00 on weekdays (10 launches); B just as often, but in the evenings.
        for (week in 0..1) for (day in 0..4) {
            engine.onLaunch(ctx(at(week * 7 + day, 9)), Cand("a"))
            engine.onLaunch(ctx(at(week * 7 + day, 19)), Cand("b"))
        }
        val tuesday9 = ctx(at(15, 9, 5))
        val l2 = engine.rank(tuesday9, apps, setOf(Rung.L2))
        assertEquals("a", l2.first().cand.key)
        // L2 alone, and blended with L0 (which slightly favours the more recent B).
        assertEquals("a", engine.rank(tuesday9, apps, setOf(Rung.L0, Rung.L2)).first().cand.key)
        val reason = l2.first().reason as Reason.Feature
        assertEquals(Family.HOUR, reason.family)
        assertEquals("Tuesdays 9–10 · 2 of your 10 opens", reason.render({ it }, { null }))
    }

    @Test
    fun `L1 Markov smoothing sums to 1 over the candidates`() {
        val engine = Engine()
        engine.onLaunch(ctx(at(0, 9)), Cand("a"))
        engine.onLaunch(ctx(at(0, 9, 1), prev = "a"), Cand("b"))
        engine.onLaunch(ctx(at(0, 9, 2), prev = "a"), Cand("b"))
        engine.onLaunch(ctx(at(0, 9, 3), prev = "a"), Cand("c"))
        for (prev in listOf("a", "b", null, "never-seen")) {
            val lp = engine.logProbs(Rung.L1, ctx(at(1, 9), prev = prev), apps)
            assertEquals(1.0, lp.sumOf { exp(it) }, 1e-12, "prev=$prev")
        }
        // (n(a,b) + 1) / (n(a) + |A|) = (2 + 1) / (3 + 6)
        val lp = engine.logProbs(Rung.L1, ctx(at(1, 9), prev = "a"), apps)
        assertEquals(3.0 / 9.0, exp(lp[1]), 1e-12)
    }

    @Test
    fun `L0 and L2 are normalised and L0 follows the half-life`() {
        val engine = Engine()
        engine.onLaunch(ctx(at(0, 9)), Cand("a"))
        engine.onLaunch(ctx(at(7, 9)), Cand("a")) // one half-life later: 1·½ + 1
        assertEquals(1.5, engine.counts.decayedAt("a", at(7, 9)), 1e-12)
        assertEquals(0.75, engine.counts.decayedAt("a", at(14, 9)), 1e-12)
        for (r in listOf(Rung.L0, Rung.L2)) {
            assertEquals(1.0, engine.logProbs(r, ctx(at(8, 9)), apps).sumOf { exp(it) }, 1e-12)
        }
        // Recency: just opened gets the β·e^0 = 1 bonus on top of the count.
        val now = at(7, 9, 1)
        val logit = L0Scorer(engine.counts).logit(now, "a")
        assertEquals(Math.log(engine.counts.decayedAt("a", now) + 0.1) + exp(-1.0 / 30), logit, 1e-12)
    }

    private fun r(key: String, p: Double) = Ranked(Cand(key), p, null)

    @Test
    fun `stickiness margin is respected`() {
        val ranker = RowRanker()
        // Last time the row was [b, a, c, d]. A newcomer e now ranks first, but within the margin.
        val previous = listOf("b", "a", "c", "d")
        val close = listOf(r("e", 0.28), r("b", 0.28), r("a", 0.27), r("c", 0.26), r("d", 0.25))
        assertEquals(listOf("b", "a", "c", "d"), ranker.rank(close, Filters(), previous).slots.map { it?.cand?.key })
        // 0.40 > 1.15 × 0.28: e takes slot 1; the others are still within the margin of b and keep theirs.
        val clear = listOf(r("e", 0.40), r("b", 0.28), r("a", 0.27), r("c", 0.26), r("d", 0.25))
        assertEquals(listOf("e", "a", "c", "d"), ranker.rank(clear, Filters(), previous).slots.map { it?.cand?.key })
        // Apps swapping order among themselves is not a challenge: both keep their own slots.
        val swapped = listOf(r("a", 0.32), r("b", 0.27), r("c", 0.2), r("d", 0.1))
        assertEquals(listOf("b", "a", "c", "d"), ranker.rank(swapped, Filters(), previous).slots.map { it?.cand?.key })
        // An app that left the top 8 loses its slot.
        val many = (0 until 12).map { r("x$it", 0.08 - it * 0.001) } + r("b", 0.01)
        assertTrue("b" !in ranker.rank(many, Filters(), previous).slots.map { it?.cand?.key })
    }

    @Test
    fun `filters remove focus-tagged, NEVER_HERE and NOT_NOW apps`() {
        val ranker = RowRanker()
        val ranked = listOf(r("a", 0.3), r("b", 0.25), r("c", 0.2), r("d", 0.15), r("e", 0.1))
        val focus = Filters(focusActive = true, focusTagged = setOf("a"), neverHere = setOf("b"), notNow = setOf("c"))
        val row = ranker.rank(ranked, focus)
        assertEquals(listOf("d", "e", null, null), row.slots.map { it?.cand?.key })
        assertTrue(row.shown.none { it.cand.key in setOf("a", "b", "c") })
        // Outside focus hours the focus tag doesn't hide anything.
        assertEquals("a", ranker.rank(ranked, focus.copy(focusActive = false)).slots[0]?.cand?.key)
    }

    @Test
    fun `confidence threshold leaves slots empty`() {
        val row = RowRanker().rank(listOf(r("a", 0.6), r("b", 0.06), r("c", 0.049), r("d", 0.01)), Filters())
        assertEquals(listOf("a", "b", null, null), row.slots.map { it?.cand?.key })
        assertEquals(listOf(1, 2, 0, 0), row.shown.map { it.slot })
    }

    @Test
    fun `follow-on takes slot 1 when L1 is confident`() {
        val ranked = listOf(r("a", 0.4), r("b", 0.3), r("c", 0.2), r("d", 0.1))
        val ranker = RowRanker()
        assertEquals("c", ranker.rank(ranked, Filters(), followOn = r("c", 0.5)).slots[0]?.cand?.key)
        assertEquals("a", ranker.rank(ranked, Filters(), followOn = r("c", 0.3)).slots[0]?.cand?.key)
    }

    @Test
    fun `L1 explanation names the previous app`() {
        val engine = Engine()
        repeat(3) { engine.onLaunch(ctx(at(0, 9, it * 2), prev = "maps"), Cand("music")) }
        val reason = engine.scorers.getValue(Rung.L1).explain(ctx(at(1, 9), prev = "maps"), Cand("music"))
        assertEquals("Often opened after Maps", reason!!.render({ if (it == "maps") "Maps" else it }, { null }))
        assertNull(engine.scorers.getValue(Rung.L1).explain(ctx(at(1, 9), prev = "maps"), Cand("a")))
    }

    @Test
    fun `ranking 300 candidates fits the 8 ms budget on the JVM`() {
        val engine = Engine()
        val cands = (0 until 300).map { Cand("app$it") }
        var ts = at(0, 0)
        repeat(5_000) { i ->
            ts += 7 * 60_000
            engine.onLaunch(ctx(ts, prev = "app${(i * 7) % 300}", place = (i % 4).toLong()), cands[(i * 13) % 300])
        }
        val q = ctx(ts + 60_000, prev = "app3", place = 1)
        val all = setOf(Rung.L0, Rung.L1, Rung.L2)
        repeat(200) { engine.rank(q, cands, all) } // warm-up
        val runs = 200
        val start = System.nanoTime()
        repeat(runs) { RowRanker().rank(engine.rank(q, cands, all), Filters()) }
        val ms = (System.nanoTime() - start) / 1e6 / runs
        println("rank+row for 300 candidates, L0+L1+L2: %.3f ms (JVM, warm)".format(ms))
        assertTrue(ms < 8.0, "took $ms ms")
    }
}
