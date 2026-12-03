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
    fun `with only a few confident apps the follow-on doesn't empty a slot`() {
        // Only a and e are above τ. Before, a was lost and slot 2 stayed empty.
        val ranked = listOf(r("a", 0.5), r("e", 0.3), r("x", 0.01))
        val row = RowRanker().rank(ranked, Filters(), previous = listOf("a", null, null, null), followOn = r("e", 0.6))
        assertEquals(listOf("e", "a", null, null), row.slots.map { it?.cand?.key })
    }
}
