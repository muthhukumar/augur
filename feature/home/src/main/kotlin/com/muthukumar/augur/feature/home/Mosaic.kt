package com.muthukumar.augur.feature.home

import com.muthukumar.augur.core.data.HomeLayout

/** Where a tile sits, in cells of a 4 column grid. */
data class Spot(val col: Int, val row: Int, val wide: Int, val high: Int) {
    val size: TileSize get() = if (high == 2) TileSize.LARGE else if (wide == 2) TileSize.WIDE else TileSize.SMALL
}

enum class TileSize { SMALL, WIDE, LARGE }

/**
 * The shape of the suggested apps: a tile is as big as Augur is sure of its app. When one app stands
 * out it gets the big tile; when none does, the first few share the room. The shapes fill the grid
 * exactly, so a row of [lines] lines always holds [HomeLayout.rowSlots] apps.
 */
object Mosaic {
    const val COLUMNS = 4

    fun spots(lines: Int, sure: Boolean): List<Spot> = when (lines) {
        1 -> List(4) { small(it, 0) }
        2 -> if (sure) listOf(LARGE, small(2, 0), small(3, 0), small(2, 1), small(3, 1))
        else listOf(wide(0, 0), wide(2, 0), wide(0, 1), small(2, 1), small(3, 1))
        else -> (if (sure) listOf(LARGE, wide(2, 0), small(2, 1), small(3, 1)) else listOf(wide(0, 0), wide(2, 0), wide(0, 1), wide(2, 1))) +
            List(4) { small(it, 2) }
    }

    private val LARGE = Spot(0, 0, 2, 2)
    private fun wide(col: Int, row: Int) = Spot(col, row, 2, 1)
    private fun small(col: Int, row: Int) = Spot(col, row, 1, 1)
}
