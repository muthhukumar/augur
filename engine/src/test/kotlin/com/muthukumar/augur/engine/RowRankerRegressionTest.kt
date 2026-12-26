package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Regressions in the row's slot rules. */
class RowRankerRegressionTest {
    private fun r(key: String, p: Double) = Ranked(Cand(key), p, null)

    @Test
    fun `an app pushed out of its slot still competes for the others`() {
        // e now beats a by more than the margin and takes slot 1. a is still the second best app and must not vanish.
        val ranked = listOf(r("e", 0.5), r("a", 0.2), r("b", 0.1), r("c", 0.08), r("d", 0.02))
        val keys = RowRanker().rank(ranked, Filters(), previous = listOf("a", "b", "c", "d")).keys
        assertEquals("e", keys[0])
        assertTrue("a" in keys) { "a was dropped from the row: $keys" }
        assertTrue(keys.none { it == null }) { "a slot was left empty: $keys" }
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
    fun `a correction still removes the app you just left, and one the row never showed isn't forced in`() {
        val ranked = listOf(r("a", 0.3), r("b", 0.2), r("c", 0.15), r("d", 0.1), r("x", 0.01))
        val hidden = RowRanker().rank(ranked, Filters(notNow = setOf("x")), previous = listOf("x", "a", "b", "c"), justUsed = "x")
        assertEquals(false, "x" in hidden.keys)
        val fromSearch = RowRanker().rank(ranked, Filters(), previous = listOf("a", "b", "c", "d"), justUsed = "x")
        assertEquals(listOf("a", "b", "c", "d"), fromSearch.keys)
    }
}
