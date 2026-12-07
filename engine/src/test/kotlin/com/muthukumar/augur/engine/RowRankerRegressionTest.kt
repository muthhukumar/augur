package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Regressions in the row's slot rules (follow-on × stickiness). */
class RowRankerRegressionTest {
    private fun r(key: String, p: Double) = Ranked(Cand(key), p, null)

    @Test
    fun `an app the follow-on pushes out of slot 1 still competes for the other slots`() {
        // Last row was [a, b, c, d]. Now the follow-on e takes slot 1. a is still the best app: it
        // must not vanish from the row (it used to stay reserved for slot 1, which e holds, and was
        // then refused every other slot).
        val ranked = listOf(r("a", 0.4), r("b", 0.2), r("c", 0.15), r("d", 0.1), r("e", 0.08))
        val row = RowRanker().rank(ranked, Filters(), previous = listOf("a", "b", "c", "d"), followOn = r("e", 0.6))
        val keys = row.slots.map { it?.cand?.key }
        assertEquals("e", keys[0])
        assertTrue("a" in keys) { "a was dropped from the row: $keys" }
        assertTrue(keys.none { it == null }) { "a slot was left empty: $keys" }
    }

    @Test
    fun `with only a few apps the follow-on doesn't empty a slot`() {
        // Before, a was lost and slot 2 stayed empty.
        val ranked = listOf(r("a", 0.5), r("e", 0.3), r("x", 0.01))
        val row = RowRanker().rank(ranked, Filters(), previous = listOf("a", null, null, null), followOn = r("e", 0.6))
        assertEquals(listOf("e", "a", "x", null), row.slots.map { it?.cand?.key })
    }

    @Test
    fun `the app you just left stays in its slot, however low it now ranks`() {
        // Open x from slot 3, press home: what follows x isn't x, so x ranks last.
        val ranked = listOf(r("a", 0.3), r("b", 0.2), r("c", 0.15), r("d", 0.1), r("e", 0.09), r("f", 0.08), r("g", 0.04), r("h", 0.03), r("x", 0.01))
        val before = listOf("a", "b", "x", "c")
        val row = RowRanker().rank(ranked, Filters(), previous = before, justUsed = "x")
        assertEquals(listOf("a", "b", "x", "c"), row.keys)
        // …and again on the next return, while it is still the last app used.
        assertEquals(row.keys, RowRanker().rank(ranked, Filters(), previous = row.keys, justUsed = "x").keys)
        // Once something else is used, it competes like any other app.
        assertEquals(false, "x" in RowRanker().rank(ranked, Filters(), previous = row.keys, justUsed = "a").keys)
    }

    @Test
    fun `the app you just left trades places with a follow-on that wants its slot`() {
        val ranked = listOf(r("a", 0.3), r("b", 0.2), r("c", 0.15), r("d", 0.1), r("x", 0.01))
        val row = RowRanker().rank(ranked, Filters(), previous = listOf("x", "a", "b", "c"), followOn = r("c", 0.9), justUsed = "x")
        assertEquals(listOf("c", "a", "b", "x"), row.keys)
    }

    @Test
    fun `a correction still removes the app you just left, and one the row never showed isn't forced in`() {
        val ranked = listOf(r("a", 0.3), r("b", 0.2), r("c", 0.15), r("d", 0.1), r("x", 0.01))
        val hidden = RowRanker().rank(ranked, Filters(notNow = setOf("x")), previous = listOf("x", "a", "b", "c"), justUsed = "x")
        assertEquals(false, "x" in hidden.keys)
        val fromSearch = RowRanker().rank(ranked, Filters(), previous = listOf("a", "b", "c", "d"), justUsed = "x")
        assertEquals(listOf("a", "b", "c", "d"), fromSearch.keys)
    }
}
