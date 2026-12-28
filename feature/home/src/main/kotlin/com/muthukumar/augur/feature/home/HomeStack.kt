package com.muthukumar.augur.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.glass
import dev.tint.Tint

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
    /** How high the now line will be once nothing moves in it; below 0 it is as high as it is. */
    var lineRests = -1
    /** Whether there is room for the people who wait. */
    var facesFit by mutableStateOf(true)
    /** The empty band between the top of the screen and home's highest part. */
    var freeTop by mutableIntStateOf(0)
    var freeBottom by mutableIntStateOf(0)
}

private const val NOW = "now"
private const val PEOPLE = "people"
private const val TOP = "top"
private const val HAIRLINE = "hairline"
private const val NUMBER = "number"
/** The sheet of glass whose highest part is [first]. */
private data class Pane(val first: HomeZone)

internal val STACK_GAP = 14.dp
/** Between the glass and what stands on it. */
private val PANE_SIDE = 8.dp
private val PANE_EDGE = 12.dp
private val PANE_GAP = 8.dp
private val PANE_SHAPE = RoundedCornerShape(30.dp)

/** [zones] in blocks: the widgets by themselves, everything else that touches on one sheet of glass. */
internal fun blocks(zones: List<HomeZone>): List<List<HomeZone>> = zones.fold(emptyList()) { all, z ->
    if (all.isEmpty() || z == HomeZone.WIDGETS || all.last().last() == HomeZone.WIDGETS) all.plusElement(listOf(z)) else all.dropLast(1).plusElement(all.last() + z)
}

/**
 * Home's parts, stacked up from the bottom, on one sheet of glass. The people, suggested apps, dock and search bar take
 * the height they need and the widgets, which have a ground of their own, get the rest. The now line sits above the
 * glass with the suggested apps: in the free space when there is some, else over what is above it, so nothing ever
 * moves because it appeared where there was no room. While a widget is in the hand ([moving]) the now line keeps its
 * place and the grid grows into what is above it. The [people] who wait are over the wallpaper at the top of the
 * screen, and only there: with no room for them besides what is going on now, the dots on their apps have to do.
 * The sheet the apps stand on is the [tank], with its [number] at the surface of the water.
 * [top] is the height of the status bar. While home is put away ([gone]) nothing is there to touch.
 */
@Composable
internal fun HomeStack(
    zones: List<HomeZone>, searchOnTop: Boolean, top: Int, moving: Boolean, measured: HomeMeasure, modifier: Modifier = Modifier, gone: () -> Boolean = { false },
    tank: Tank? = null, number: @Composable () -> Unit = {}, people: @Composable () -> Unit = {}, now: @Composable () -> Unit, zone: @Composable (HomeZone) -> Unit,
) {
    val seen = animateFloatAsState(if (measured.facesFit) 1f else 0f, Tint.motion.page(), label = "faces")
    Layout(
        content = {
            for (z in zones) if (z != HomeZone.WIDGETS) key(Pane(z)) { Box(Modifier.layoutId(Pane(z)).clears().glass(PANE_SHAPE).holds(tank, z)) }
            Box(Modifier.layoutId(HAIRLINE).clears().background(Tint.colors.ink.copy(alpha = .15f)))
            for (z in zones) key(z) {
                // Apps and faces are put away one by one, these two as a whole.
                val whole = if (z == HomeZone.WIDGETS || z == HomeZone.SEARCH) Modifier.gathered() else Modifier
                Box(Modifier.layoutId(z).then(whole), propagateMinConstraints = true) { zone(z) }
            }
            if (tank != null) Box(Modifier.layoutId(NUMBER).clears().floatsOn(tank)) { number() }
            if (searchOnTop) Box(Modifier.layoutId(TOP).gathered(), propagateMinConstraints = true) { zone(HomeZone.SEARCH) }
            Box(Modifier.layoutId(NOW).gathered(), propagateMinConstraints = true) { now() }
            Box(Modifier.layoutId(PEOPLE).gathered().graphicsLayer { alpha = seen.value }) { people() }
        },
        modifier = modifier.fillMaxSize(),
    ) { parts, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val gap = STACK_GAP.roundToPx()
        val side = PANE_SIDE.roundToPx()
        val edge = PANE_EDGE.roundToPx()
        val between = PANE_GAP.roundToPx()
        val line1 = 1.dp.roundToPx()
        val inset = CELL_INSET.roundToPx() // the grid's own padding: its widgets line up with the glass
        val row = Constraints(minWidth = w, maxWidth = w)
        val onGlass = Constraints(minWidth = w - 2 * side, maxWidth = w - 2 * side)
        val placed = zones.filter { it != HomeZone.WIDGETS }.associateWith { z -> parts.first { it.layoutId == z }.measure(onGlass) }.toMutableMap()
        val bar = parts.firstOrNull { it.layoutId == TOP }?.measure(row)
        val line = parts.first { it.layoutId == NOW }.measure(row)
        val faces = parts.first { it.layoutId == PEOPLE }.measure(Constraints(maxWidth = w))

        // The search bar is as round as the glass, so it lies closer to its edge.
        fun edgeAt(z: HomeZone) = if (z == HomeZone.SEARCH) side else edge
        fun parted(a: HomeZone, b: HomeZone) = a != b && setOf(a, b) == setOf(HomeZone.ROW, HomeZone.DOCK)
        fun after(a: HomeZone, b: HomeZone) = if (parted(a, b)) 2 * between + line1 else between
        fun height(block: List<HomeZone>): Int =
            if (block.first() == HomeZone.WIDGETS) placed[HomeZone.WIDGETS]?.height ?: 0
            else edgeAt(block.first()) + block.sumOf { placed.getValue(it).height } + block.zipWithNext(::after).sum() + edgeAt(block.last())

        val freeTop = top + if (bar == null) 0 else bar.height + gap
        val there = zones.filter { it == HomeZone.WIDGETS || placed.getValue(it).height > 0 }
        val room = (h - freeTop - blocks(there).filter { it.first() != HomeZone.WIDGETS }.sumOf { height(it) + gap }).coerceAtLeast(0)
        val gridWidth = w + 2 * inset
        // Whether there is room is decided for where the line comes to rest, once, and not on the way there.
        val rests = if (measured.lineRests < 0) line.height else measured.lineRests
        val kept = if (moving && measured.lineFits) line.height + gap else 0
        placed[HomeZone.WIDGETS] = parts.first { it.layoutId == HomeZone.WIDGETS }
            .measure(Constraints(minWidth = gridWidth, maxWidth = gridWidth, maxHeight = (room - kept).coerceAtLeast(0)))
        val stack = blocks(there.filter { placed.getValue(it).height > 0 })
        val used = stack.sumOf(::height) + gap * (stack.size - 1).coerceAtLeast(0)
        val free = h - freeTop - used
        val waiting = (if (faces.height > 0) faces.height + gap else 0).takeIf { free >= it + if (rests > 0) OPEN_HEIGHT.roundToPx() + gap else 0 } ?: 0
        val fits = free >= maxOf(rests, 1) + gap
        val below = stack.firstOrNull { HomeZone.ROW in it } ?: stack.firstOrNull { it.first() != HomeZone.WIDGETS }
        val panes = stack.filter { it.first() != HomeZone.WIDGETS }.associateWith { b -> parts.first { it.layoutId == Pane(b.first()) }.measure(Constraints.fixed(w, height(b))) }
        val full = stack.firstOrNull { HomeZone.ROW in it } ?: stack.firstOrNull { HomeZone.DOCK in it }
        val figure = parts.firstOrNull { it.layoutId == NUMBER }?.measure(Constraints(maxWidth = w))
        val hairline = parts.first { it.layoutId == HAIRLINE }.measure(Constraints.fixed(w - 2 * side - 2 * edge, line1))

        layout(w, h) {
            val gone = gone()
            val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
            var y = h
            var lineY = h - line.height
            for (block in stack.asReversed()) {
                y -= height(block)
                if (!gone) {
                    val pane = panes[block]
                    if (pane == null) placed.getValue(HomeZone.WIDGETS).place(-inset, y)
                    else {
                        pane.place(0, y)
                        var at = y + edgeAt(block.first())
                        block.forEachIndexed { i, z ->
                            placed.getValue(z).let {
                                it.place(side, at)
                                if (block === full && (z == HomeZone.PEOPLE || z == HomeZone.SEARCH)) taken += (at - y).toFloat()..(at - y + it.height).toFloat()
                                at += it.height
                            }
                            val next = block.getOrNull(i + 1) ?: return@forEachIndexed
                            if (parted(z, next)) hairline.place(side + edge, at + between)
                            at += after(z, next)
                        }
                        if (block === full && figure != null) figure.place(w - figure.width, y)
                    }
                }
                if (block === below) {
                    lineY = y - gap - line.height
                    // What is above makes way as the line grows, the gap between them included.
                    if (fits) y -= line.height + minOf(gap, line.height)
                }
                y -= gap
            }
            if (!gone) {
                tank?.stands(full?.first(), full?.let(::height) ?: 0, taken)
                bar?.place(0, top)
                if (line.height > 0) line.place(0, lineY, zIndex = 1f)
                if (waiting > 0 || seen.value > 0f) faces.place(0, freeTop)
            }
            measured.gridWidth = gridWidth
            measured.gridRoom = room
            measured.facesFit = waiting > 0 || faces.height == 0
            if (!moving) { measured.free = free - waiting; measured.lineFits = fits }
            measured.freeTop = freeTop + waiting
            measured.freeBottom = maxOf(measured.freeTop, (y + gap).coerceAtMost(h))
        }
    }
}
