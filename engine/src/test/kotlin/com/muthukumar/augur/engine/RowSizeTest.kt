package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The row has as many slots as the home layout gives it. */
class RowSizeTest {
    private val ranked = (1..20).map { Ranked(Cand("app%02d".format(it)), 0.5 / it, null) }

    @Test fun `six slots fill six and the next eight wait behind them`() {
        val row = RowRanker(RowConfig(slots = 6)).rank(ranked, Filters())
        assertEquals((1..6).map { "app%02d".format(it) }, row.keys)
        assertEquals((7..14).map { "app%02d".format(it) }, row.more.map { it.cand.key })
        assertEquals((7..14).toList(), row.more.map { it.slot })
    }

    @Test fun `a hidden row shows nothing and is ready to fill when it is shown again`() {
        val none = RowRanker(RowConfig(slots = 0)).rank(ranked, Filters(), previous = listOf("app03"))
        assertTrue(none.slots.isEmpty())
        assertEquals((1..8).map { "app%02d".format(it) }, none.more.map { it.cand.key })
    }
}
