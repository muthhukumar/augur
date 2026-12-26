package com.muthukumar.augur.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.design.Ground
import com.muthukumar.augur.core.design.OnGround
import dev.tint.MorphOrigin
import dev.tint.Tint
import dev.tint.meltContentAlpha
import dev.tint.meltSurfaceAlpha
import dev.tint.morphContentAlpha
import dev.tint.morphFrom

private val EDGE = 12.dp
private val RADIUS = 28.dp

/**
 * A held app's tile grows into its card, on the app's own [ground], and shrinks back into the tile. [held] null
 * closes it. The card lies over the tile it came from; an app held in search or the dock grows from there.
 */
@Composable
internal fun GrownCard(held: Held.App?, ground: @Composable (Held.App) -> Ground, onDismiss: () -> Unit, content: @Composable ColumnScope.(Held.App) -> Unit) {
    // The last one stays while its card shrinks.
    var shown by remember { mutableStateOf(held) }
    if (held != null && shown != held) shown = held
    val progress = remember { Animatable(0f) }
    val motion = Tint.motion
    LaunchedEffect(held != null) {
        progress.animateTo(if (held != null) 1f else 0f, motion.page())
        if (held == null) shown = null
    }
    val it = shown ?: return
    val open = held != null
    BackHandler(open, onDismiss)
    val dismiss by rememberUpdatedState(onDismiss)
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density)
    val bottom = WindowInsets.navigationBars.union(WindowInsets.ime).getBottom(density)
    var place by remember { mutableStateOf(Offset.Zero) }
    val colors = ground(it)
    val shape = RoundedCornerShape(RADIUS)
    Box(
        Modifier.fillMaxSize()
            .drawBehind { drawRect(Color.Black.copy(alpha = .66f * progress.value)) }
            .then(if (open) Modifier.pointerInput(Unit) { detectTapGestures { dismiss() } } else Modifier), // while it closes, home already feels his touch
    ) {
        Layout(
            content = {
                Box(
                    Modifier
                        .graphicsLayer {
                            val p = progress.value
                            val from = it.at ?: Rect(place + Offset(size.width * .3f, size.height * .4f), Size(size.width * .4f, size.height * .2f))
                            morphFrom(MorphOrigin(from, DISC_CELL / 2), p, place.x, place.y)
                            alpha = if (open) 1f else meltSurfaceAlpha(p)
                        }
                        .clip(shape).background(colors.color)
                        .then(if (open) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier) // a tap beside its parts doesn't close it
                        .semantics { paneTitle = it.app.label }.testTag("card"),
                ) {
                    OnGround(colors) {
                        Column(
                            Modifier.fillMaxWidth().graphicsLayer { alpha = if (open) morphContentAlpha(progress.value) else meltContentAlpha(progress.value) }
                                .verticalScroll(rememberScrollState()),
                        ) { content(it) }
                    }
                }
            },
        ) { (card), constraints ->
            val edge = EDGE.roundToPx()
            val low = bottom + edge
            val width = constraints.maxWidth - 2 * edge
            val p = card.measure(Constraints(width, width, 0, (constraints.maxHeight - top - edge - low).coerceAtLeast(0)))
            layout(constraints.maxWidth, constraints.maxHeight) {
                // Its lower edge where the tile's is, as far as the screen allows.
                val end = it.at?.bottom ?: (constraints.maxHeight * .7f)
                val y = (end - p.height).toInt().coerceIn(top + edge, (constraints.maxHeight - low - p.height).coerceAtLeast(top + edge))
                place = Offset(edge.toFloat(), y.toFloat())
                p.place(edge, y)
            }
        }
    }
}
