package com.muthukumar.augur.feature.home

import android.content.Context
import android.appwidget.AppWidgetProviderInfo
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.muthukumar.augur.core.data.Cell
import com.muthukumar.augur.core.data.GridItem
import com.muthukumar.augur.core.data.WidgetGrid
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Button
import dev.tint.ButtonKind
import dev.tint.PageDots
import dev.tint.Text
import dev.tint.Tint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

private val CORNER = RoundedCornerShape(24.dp)
/** Half of [WidgetGrid.CELL_PAD]: the space around a widget inside its cells. */
internal val CELL_INSET = 4.dp
/** The shortest a grid row is drawn to make everything fit; past that the grid scrolls. */
private const val MIN_CELL_H = 48f
/** A widget is told its new size once the size has stopped changing. */
private const val SETTLE_MS = 150L
/** Held this long over another widget, the one in the hand would join it in a stack. */
private const val STACK_HOLD_MS = 450L

/** What home hears from the grid. */
@Stable
internal interface WidgetTouch {
    fun hold(group: WidgetGroup, w: HomeWidget, at: Rect?)
    /** A hold turned into moving, so its menu goes away; or the move ended. */
    fun moving(on: Boolean)
}

/** What the grid asks of the widgets it draws, and tells about them. */
internal interface WidgetKeeper {
    fun best(g: WidgetGroup): Int?
    fun shown(group: Int, w: HomeWidget?)
    fun tapped(w: HomeWidget)
    fun swiped(w: HomeWidget)
    fun place(key: Int, cell: Cell)
    fun stack(moving: Int, target: Int)
    fun remove(id: Int)
}

/** Makes the view of a hosted widget. */
internal typealias WidgetViews = (activity: Context, id: Int, info: AppWidgetProviderInfo) -> HomeWidgetView

/** A widget being moved: how far the finger took it, and where it would land. */
@Stable
private class Move {
    var group by mutableStateOf<Int?>(null)
    var by by mutableStateOf(Offset.Zero)
    var to by mutableStateOf<Cell?>(null)
    /** The group it is held over, and whether it has been there long enough to join it. */
    var over by mutableStateOf<Int?>(null)
    var joins by mutableStateOf(false)

    fun end() { group = null; by = Offset.Zero; to = null; over = null; joins = false }
}

/**
 * Home's widgets on a grid whose rows count up from the bottom ([WidgetGrid]), so it grows into the
 * free space above. Hold a widget for its menu, or hold and drag it: the cells show, the others make
 * room, and holding it over another one stacks them. Given less height than it needs, the rows draw
 * shorter, so no widget is pushed off the screen.
 */
@Composable
internal fun WidgetGridZone(state: WidgetKeeper, views: WidgetViews, groups: List<WidgetGroup>, spec: GridSpec, visit: Int, touch: WidgetTouch) {
    val move = remember { Move() }
    val haptics = rememberAugurHaptics()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val used = WidgetGrid.rowsUsed(groups.map { GridItem(it.key, it.cell) })
        if (used == 0) return@BoxWithConstraints
        val room = if (constraints.hasBoundedHeight) maxHeight.value else Float.POSITIVE_INFINITY
        // While one is in the hand every row that fits shows, so any free place can take it.
        val rows = if (move.group != null) maxOf(minOf(spec.maxRows, (room / spec.cellH + .01f).toInt()), used) else used
        val cellH = (room / rows).coerceIn(minOf(spec.cellH, MIN_CELL_H), spec.cellH)
        val cw = with(LocalDensity.current) { spec.cellW.dp.toPx() }
        val ch = with(LocalDensity.current) { cellH.dp.toPx() }
        val scrolls = cellH * rows > room + 0.5f

        LaunchedEffect(move.over) {
            move.joins = false
            if (move.over == null) return@LaunchedEffect
            delay(STACK_HOLD_MS)
            move.joins = true
            haptics.longPress()
        }

        Box(
            Modifier.fillMaxWidth()
                // Rows count up from the bottom, so a grid that doesn't fit starts scrolled to the bottom.
                .then(if (scrolls) Modifier.height(room.dp).verticalScroll(rememberScrollState(), reverseScrolling = true) else Modifier)
                .height((cellH * rows).dp).testTag("widgets"),
        ) {
            if (move.group != null) Cells(spec.cols, rows, cw, ch, move.to?.takeIf { !move.joins })
            for (g in groups) key(g.key) {
                val inHand = move.group == g.key
                val spring = Tint.motion.page<Float>()
                val x by animateFloatAsState(g.cell.col * cw, spring, label = "x")
                val y by animateFloatAsState(WidgetGrid.topOnScreen(g.cell, rows) * ch, spring, label = "y")
                val w by animateFloatAsState(g.cell.spanX * spec.cellW, spring, label = "w")
                val h by animateFloatAsState(g.cell.spanY * cellH, spring, label = "h")
                val lift by animateFloatAsState(if (inHand) 1.03f else if (move.over == g.key && move.joins) .95f else 1f, Tint.motion.press(), label = "lift")
                val by = if (inHand) move.by else Offset.Zero
                Box(
                    Modifier
                        .zIndex(if (inHand) 1f else 0f)
                        .offset { IntOffset((x + by.x).roundToInt(), (y + by.y).roundToInt()) }
                        .size(w.dp, h.dp)
                        .graphicsLayer { scaleX = lift; scaleY = lift; alpha = if (inHand && move.over != null) .7f else 1f }
                        .padding(CELL_INSET),
                ) {
                    val sizeDp = g.cell.spanX * spec.cellW - WidgetGrid.CELL_PAD to g.cell.spanY * cellH - WidgetGrid.CELL_PAD
                    GroupView(
                        state, views, g, visit, sizeDp,
                        onHold = { widget, at -> haptics.longPress(); touch.hold(g, widget, at) },
                        onMove = { d ->
                            if (move.group == null) touch.moving(true)
                            move.group = g.key
                            move.by = d
                            val c = g.cell
                            val left = c.col * cw + d.x
                            val top = WidgetGrid.topOnScreen(c, rows) * ch + d.y
                            val fromTop = (top / ch).roundToInt().coerceIn(0, (rows - c.spanY).coerceAtLeast(0))
                            val to = Cell((left / cw).roundToInt().coerceIn(0, spec.cols - c.spanX), WidgetGrid.rowAt(fromTop, c.spanY, rows), c.spanX, c.spanY)
                            if (to != move.to) { move.to = to; haptics.tick() }
                            val centre = ((left / cw) + c.spanX / 2f).toInt() to WidgetGrid.rowUnder(top / ch + c.spanY / 2f, rows)
                            move.over = groups.firstOrNull { it.key != g.key && it.cell.contains(centre.first, centre.second) }?.key
                        },
                        onDrop = {
                            val over = move.over
                            val to = move.to
                            if (over != null && move.joins) { haptics.confirm(); state.stack(g.key, over) } else if (to != null && to != g.cell) state.place(g.key, to)
                            move.end()
                            touch.moving(false)
                        },
                    )
                    if (move.joins && move.over == g.key) Box(
                        Modifier.fillMaxSize().clip(CORNER).background(Tint.colors.accent.copy(alpha = .75f)), contentAlignment = Alignment.Center,
                    ) { Text("Stack them", style = Tint.type.rowStrong, color = Tint.colors.onAccent) }
                }
            }
        }
    }
}

/** The cells of the grid, and where the widget in the hand would land. */
@Composable
private fun Cells(cols: Int, rows: Int, cw: Float, ch: Float, target: Cell?) {
    val ink = Tint.colors.ink
    Box(
        Modifier.fillMaxSize().drawBehind {
            val inset = CELL_INSET.toPx()
            for (y in 0 until rows) for (x in 0 until cols) drawRoundRect(
                ink.copy(alpha = .09f), Offset(x * cw + inset, y * ch + inset), Size(cw - 2 * inset, ch - 2 * inset), CornerRadius(12.dp.toPx()),
            )
            if (target != null) drawRoundRect(
                ink.copy(alpha = .8f), Offset(target.col * cw + inset, WidgetGrid.topOnScreen(target, rows) * ch + inset),
                Size(target.spanX * cw - 2 * inset, target.spanY * ch - 2 * inset), CornerRadius(24.dp.toPx()), Stroke(2.dp.toPx()),
            )
        },
    )
}

/** A group's widgets: one, a stack to swipe through, or a note that its app is gone. */
@Composable
private fun GroupView(
    state: WidgetKeeper, views: WidgetViews, g: WidgetGroup, visit: Int, sizeDp: Pair<Float, Float>,
    onHold: (HomeWidget, Rect?) -> Unit, onMove: (Offset) -> Unit, onDrop: () -> Unit,
) {
    val live = g.members.filter { it.info != null }
    if (live.isEmpty()) {
        Gone(g.members.first()) { state.remove(g.members.first().id) }
        return
    }
    val bounds = rememberBounds()
    val scope = rememberCoroutineScope()
    val width = with(LocalDensity.current) { sizeDp.first.dp.toPx() }
    var index by rememberSaveable(g.key) { mutableIntStateOf(0) }
    val ids = live.map { it.id }
    // Chosen on return home, never under your eyes; a pinned one stays until its pin runs out.
    LaunchedEffect(visit, ids) { state.best(g)?.let(ids::indexOf)?.takeIf { it >= 0 }?.let { index = it } }
    if (index > live.lastIndex) index = 0
    val front = live[index]
    LaunchedEffect(front.id) { state.shown(g.key, front) }
    DisposableEffect(g.key) { onDispose { state.shown(g.key, null) } }
    val offset = remember { Animatable(0f) }
    val motion = Tint.motion
    val haptics = rememberAugurHaptics()

    // The views keep their gestures; what those do changes with the cell the group sits in.
    val held by rememberUpdatedState(onHold)
    val moved by rememberUpdatedState(onMove)
    val dropped by rememberUpdatedState(onDrop)

    fun gestures(w: HomeWidget) = object : WidgetGestures {
        override fun onTap() = state.tapped(w)
        override fun onHold() = held(w, bounds.value)
        override fun onCarry(dx: Float, dy: Float) = moved(Offset(dx, dy))
        override fun onDrop() = dropped()

        override fun onSwipe(dx: Float) {
            val past = index == 0 && dx > 0 || index == live.lastIndex && dx < 0
            scope.launch { offset.snapTo(if (past) rubber(dx, width) else dx) }
        }

        override fun onSwipeEnd(velocityX: Float) {
            scope.launch {
                val by = when {
                    offset.value < -width * .35f || velocityX < -FLING -> 1
                    offset.value > width * .35f || velocityX > FLING -> -1
                    else -> 0
                }
                val to = index + by
                if (by != 0 && to in live.indices) {
                    val leaving = live[index]
                    offset.animateTo(-by * width, motion.page(), velocityX)
                    index = to // the same frame: the strip moves one page and the offset goes back to 0
                    offset.snapTo(0f)
                    haptics.tick()
                    state.swiped(leaving)
                } else offset.animateTo(0f, motion.page(), velocityX)
            }
        }
    }

    Box(
        bounds.modifier.fillMaxSize().clip(CORNER).semantics {
            contentDescription = if (live.size == 1) "${front.label} widget" else "${front.label} widget, ${index + 1} of ${live.size}"
            customActions = buildList {
                add(CustomAccessibilityAction("Widget menu") { onHold(front, bounds.value); true })
                if (live.size > 1) add(CustomAccessibilityAction("Next widget") { index = (index + 1) % live.size; true })
            }
        },
    ) {
        // Every widget of a stack stays laid out side by side, so a swipe never shows a blank one.
        live.forEachIndexed { i, w ->
            key(w.id) {
                Box(Modifier.fillMaxSize().offset { IntOffset(((i - index) * width + offset.value).roundToInt(), 0) }) {
                    Hosted(views, w, sizeDp, swipes = live.size > 1, remember(w, live, width) { gestures(w) })
                }
            }
        }
        if (live.size > 1) {
            val dots by animateFloatAsState(if (offset.isRunning || offset.value != 0f) 1f else 0f, motion.page(), label = "dots")
            if (dots > 0f) PageDots(live.size, index, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).alpha(dots).onWallpaper(CircleShape))
        }
    }
}

private const val FLING = 900f

/** Past the ends a stack gives way less and less: at most 30% of its width. */
private fun rubber(dx: Float, w: Float): Float = sign(dx) * w * .3f * (1f - 1f / (abs(dx) / w * 3f + 1f))

@Composable
private fun Hosted(views: WidgetViews, w: HomeWidget, sizeDp: Pair<Float, Float>, swipes: Boolean, gestures: WidgetGestures) {
    val activity = LocalContext.current
    val info = w.info ?: return
    // One view per widget, made with the activity: widgets inflate with its theme.
    val view = remember(w.id) { views(activity, w.id, info) }
    LaunchedEffect(view, sizeDp) {
        delay(SETTLE_MS)
        view.fitTo(sizeDp.first, sizeDp.second)
    }
    AndroidView(
        factory = { view.also { (it.parent as? ViewGroup)?.removeView(it) } },
        update = { it.gestures = gestures; it.swipes = swipes },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun Gone(w: HomeWidget, onRemove: () -> Unit) {
    // A widget is often one row high and full width: there the words and the button share a line.
    BoxWithConstraints(Modifier.fillMaxSize().onWallpaper(CORNER).padding(horizontal = 14.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        val words = @Composable { modifier: Modifier -> Text("Its app was removed", modifier, Tint.type.caption, Tint.colors.ink2, maxLines = 2) }
        val remove = @Composable { Button("Remove", onRemove, kind = ButtonKind.Secondary, small = true) }
        if (maxWidth >= 200.dp) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { words(Modifier.weight(1f, fill = false)); remove() }
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { words(Modifier); remove() }
    }
}
