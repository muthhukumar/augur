package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.data.HomeZone

/** What home measured, in pixels. */
@Stable
internal class HomeMeasure {
    /** The widgets' width, and the height the other parts leave for them. */
    var gridWidth by mutableIntStateOf(0)
    var gridRoom by mutableIntStateOf(0)
    /** The height that is left when everything but the now line has its place. */
    var free by mutableIntStateOf(0)
    /** Whether the now line has a place of its own, rather than lying over what is above it. */
    var lineFits = false
    /** The empty band between the top of the screen and home's highest part. */
    var freeTop by mutableIntStateOf(0)
    var freeBottom by mutableIntStateOf(0)
}

private const val NOW = "now"
private const val PEOPLE = "people"
private const val TOP = "top"
internal val STACK_GAP = 14.dp

/**
 * Home's parts, stacked up from the bottom. The suggested apps, dock and search bar take the height
 * they need and the widgets get the rest. The now line sits above the suggested apps: in the free
 * space when there is some, else over what is above it, so nothing ever moves because it appeared
 * where there was no room. While a widget is in the hand ([moving]) the now line keeps its place and
 * the grid grows into what is above it. The [people] who wait are over the wallpaper at the top of the screen,
 * and only there: with no room for them besides what is going on now, the dots on their apps have to do.
 * [top] is the height of the status bar.
 */
@Composable
internal fun HomeStack(
    zones: List<HomeZone>, searchOnTop: Boolean, top: Int, moving: Boolean, measured: HomeMeasure, modifier: Modifier = Modifier,
    people: @Composable () -> Unit = {}, now: @Composable () -> Unit, zone: @Composable (HomeZone) -> Unit,
) {
    Layout(
        content = {
            for (z in zones) key(z) { Box(Modifier.layoutId(z), propagateMinConstraints = true) { zone(z) } }
            if (searchOnTop) Box(Modifier.layoutId(TOP), propagateMinConstraints = true) { zone(HomeZone.SEARCH) }
            Box(Modifier.layoutId(NOW), propagateMinConstraints = true) { now() }
            Box(Modifier.layoutId(PEOPLE)) { people() }
        },
        modifier = modifier.fillMaxSize(),
    ) { parts, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val gap = STACK_GAP.roundToPx()
        val inset = CELL_INSET.roundToPx() // the grid's own padding: its widgets line up with the tiles
        val row = Constraints(minWidth = w, maxWidth = w)
        val placed = zones.filter { it != HomeZone.WIDGETS }.associateWith { z -> parts.first { it.layoutId == z }.measure(row) }.toMutableMap()
        val bar = parts.firstOrNull { it.layoutId == TOP }?.measure(row)
        val line = parts.first { it.layoutId == NOW }.measure(row)
        val faces = parts.first { it.layoutId == PEOPLE }.measure(Constraints(maxWidth = w))

        val freeTop = top + if (bar == null) 0 else bar.height + gap
        val room = (h - freeTop - placed.values.sumOf { it.height + gap }).coerceAtLeast(0)
        val gridWidth = w + 2 * inset
        val kept = if (moving && measured.lineFits) line.height + gap else 0
        placed[HomeZone.WIDGETS] = parts.first { it.layoutId == HomeZone.WIDGETS }
            .measure(Constraints(minWidth = gridWidth, maxWidth = gridWidth, maxHeight = (room - kept).coerceAtLeast(0)))
        val stack = zones.filter { placed.getValue(it).height > 0 }
        val used = stack.sumOf { placed.getValue(it).height } + gap * (stack.size - 1).coerceAtLeast(0)
        val free = h - freeTop - used
        val waiting = (if (faces.height > 0) faces.height + gap else 0).takeIf { free >= it + if (line.height > 0) OPEN_HEIGHT.roundToPx() + gap else 0 } ?: 0
        val fits = free >= line.height + gap
        val below = if (HomeZone.ROW in stack) HomeZone.ROW else stack.firstOrNull { it != HomeZone.WIDGETS }

        layout(w, h) {
            var y = h
            var lineY = h - line.height
            for (z in stack.asReversed()) {
                val p = placed.getValue(z)
                y -= p.height
                p.place(if (z == HomeZone.WIDGETS) -inset else 0, y)
                if (z == below) {
                    lineY = y - gap - line.height
                    if (fits && line.height > 0) y = lineY
                }
                y -= gap
            }
            bar?.place(0, top)
            if (line.height > 0) line.place(0, lineY, zIndex = 1f)
            if (waiting > 0) faces.place(0, freeTop)
            measured.gridWidth = gridWidth
            measured.gridRoom = room
            if (!moving) { measured.free = free - waiting; measured.lineFits = fits }
            measured.freeTop = freeTop + waiting
            measured.freeBottom = maxOf(measured.freeTop, (y + gap).coerceAtMost(h))
        }
    }
}
