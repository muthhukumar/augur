package com.muthukumar.augur.feature.home

import com.muthukumar.augur.core.data.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class MosaicTest {
    @Test fun `every shape holds the row's apps and fills the grid without overlaps`() {
        for (lines in 1..HomeLayout.MAX_LINES) for (sure in listOf(true, false)) {
            val spots = Mosaic.spots(lines, sure)
            assertEquals("$lines lines, sure $sure", HomeLayout(rowLines = lines).rowSlots, spots.size)
            val cells = spots.flatMap { s -> (s.col until s.col + s.wide).flatMap { c -> (s.row until s.row + s.high).map { r -> c to r } } }
            assertEquals((0 until 4).flatMap { c -> (0 until lines).map { r -> c to r } }.toSet(), cells.toSet())
            assertEquals(4 * lines, cells.size)
        }
    }

    @Test fun `the big tile is only for an app that stands out, and it comes first`() {
        assertEquals(TileSize.LARGE, Mosaic.spots(3, sure = true).first().size)
        assertEquals(0, Mosaic.spots(3, sure = false).count { it.size == TileSize.LARGE })
    }
}
