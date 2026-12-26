package com.muthukumar.augur.feature.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.RowEntry
import dev.tint.Tint
import kotlinx.coroutines.withTimeoutOrNull

/** An app in the hand, from the row ([entry]) or from the dock ([slot]). */
data class Carried(val app: AppEntry, val entry: RowEntry? = null, val slot: Int? = null)

/** An app on its way to a dock slot. The slots say where they are; the one under the finger takes it. */
@Stable
class DockDrag {
    var item by mutableStateOf<Carried?>(null)
        private set
    /** The finger, in window coordinates. */
    var pointer by mutableStateOf(Offset.Zero)
        private set
    private val slots = mutableStateMapOf<Int, Rect>()

    /** The slot under the finger. */
    val over: Int? get() = if (item == null) null else slots.entries.firstOrNull { it.value.inflate(SLOP).contains(pointer) }?.key

    fun start(i: Carried, at: Offset) { item = i; pointer = at }
    fun move(at: Offset) { pointer = at }
    fun cancel() { item = null }

    /** Lets go: what was carried and the slot it lands in, if any. */
    fun drop(): Pair<Carried, Int?>? = item?.let { it to over }.also { item = null }

    fun target(slot: Int): Modifier = Modifier.onGloballyPositioned { slots[slot] = it.boundsInWindow() }
    fun forget(slot: Int) { slots.remove(slot) }

    private companion object { const val SLOP = 24f }
}

/**
 * Tap, hold, or hold and carry. [onHold] runs when the hold is recognised, with the finger still down;
 * moving on from there calls [onCarry] and then [onMove] and [onDrop] with window positions. Before
 * the hold, a scroll around it takes the movement as usual.
 *
 * Carrying always ends in [onDrop] or [onCancel]: the system can take the gesture away, and what is
 * carried can leave the screen.
 */
@Composable
fun Modifier.holdable(
    onTap: () -> Unit,
    onHold: () -> Unit,
    onCarry: ((Offset) -> Unit)? = null,
    onMove: (Offset) -> Unit = {},
    onDrop: () -> Unit = {},
    onCancel: () -> Unit = {},
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .95f else 1f, Tint.motion.press(), label = "press")
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val carry by rememberUpdatedState(onCarry)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)
    val cancel by rememberUpdatedState(onCancel)
    return this
        .onGloballyPositioned { coordinates = it }
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .semantics {
            onClick { tap(); true }
            onLongClick { hold(); true }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume() // home's own taps and holds don't see it
                val press = PressInteraction.Press(down.position)
                source.tryEmit(press)
                val slop = viewConfiguration.touchSlop
                val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var end: Early? = null
                    while (end == null) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        end = when {
                            c == null -> Early.CANCEL
                            c.changedToUp() -> { c.consume(); Early.TAP }
                            c.isConsumed || (c.position - down.position).getDistance() > slop -> Early.CANCEL
                            else -> null
                        }
                    }
                    end
                }
                source.tryEmit(if (early == Early.TAP) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                if (early != null) { if (early == Early.TAP) tap(); return@awaitEachGesture }

                hold()
                var carrying = false
                var dropped = false
                try {
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val window = coordinates?.takeIf { it.isAttached }?.localToWindow(c.position) ?: c.position
                        if (!c.pressed) {
                            if (c.isConsumed) break // the system took it
                            c.consume()
                            if (carrying) { dropped = true; drop() }
                            break
                        }
                        if (!carrying && carry != null && (c.position - down.position).getDistance() > slop) {
                            carrying = true
                            carry?.invoke(window)
                        }
                        if (carrying) { c.consume(); move(window) }
                    }
                } finally {
                    // Also when what is carried has left the screen.
                    if (carrying && !dropped) cancel()
                }
            }
        }
}

private enum class Early { TAP, CANCEL }
