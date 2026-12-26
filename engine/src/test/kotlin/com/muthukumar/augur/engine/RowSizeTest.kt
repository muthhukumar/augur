package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RowSizeTest {
    private val ranked = (1..20).map { Ranked(Cand("app%02d".format(it)), 0.5 / it, null) }

        val row = RowRanker(RowConfig(slots = 6)).rank(ranked, Filters())
        assertEquals((1..6).map { "app%02d".format(it) }, row.keys)
    }

        val none = RowRanker(RowConfig(slots = 0)).rank(ranked, Filters(), previous = listOf("app03"))
        assertTrue(none.slots.isEmpty())
    }
}
