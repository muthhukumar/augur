package com.muthukumar.augur.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Limit
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Tint
import kotlin.math.roundToInt

private val LINE_GAP = 4.dp

/** What home knows about an app besides its name. */
@Immutable
data class AppNews(
    /** His own limit for the app: its disc fills up with it. */
    val limit: Limit? = null,
    /** How many notifications wait in it. */
    val waiting: Int = 0,
)

/**
 * The apps Augur expects him to want, as small signs on the glass. Only the few he probably wants now stand on a disc
 * of their colour ([lit]). When he comes home, they slide to where they belong now; while he looks, nothing moves.
 */
@Composable
internal fun Suggestions(
    row: LiveRow?,
    layout: HomeLayout,
    lit: Set<String>,
    news: (String) -> AppNews,
    carried: Carried?,
    canCarry: Boolean,
    touch: HomeTouch,
    modifier: Modifier = Modifier,
) {
    val start = remember { booleanArrayOf(true) } // the first row of all is there at once
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cellW = maxWidth / HomeLayout.TILES_IN_LINE
        val pitch = DISC_CELL + LINE_GAP
        Box(
            Modifier.fillMaxWidth().height(pitch * layout.rowLines - LINE_GAP)
                .semantics { contentDescription = "Suggested apps" }.testTag("suggestions"),
        ) {
            row?.slots?.take(layout.rowSlots)?.forEachIndexed { i, e ->
                if (e != null) key(e.key) {
                    val place = with(LocalDensity.current) { Offset((cellW * (i % HomeLayout.TILES_IN_LINE)).toPx(), (pitch * (i / HomeLayout.TILES_IN_LINE)).toPx()) }
                    val at = remember { Animatable(place, Offset.VectorConverter) }
                    val shown = remember { Animatable(if (start[0]) 1f else 0f) }
                    val motion = Tint.motion
                    LaunchedEffect(place) { if (at.targetValue != place) at.animateTo(place, motion.page()) }
                    LaunchedEffect(Unit) { start[0] = false; shown.animateTo(1f, motion.page()) }
                    Suggested(
                        e, lit = e.key in lit, news(e.app.pkg), held = carried?.entry?.key == e.key, canCarry, touch,
                        Modifier.placeAt { at.value }.size(cellW, DISC_CELL).gathered().graphicsLayer {
                            alpha = shown.value
                            scaleX = .9f + .1f * shown.value
                            scaleY = scaleX
                        },
                    )
                }
            }
        }
    }
}

/**
 * The apps on home that are in colour: the likeliest ones of the row and the [dock] that together make up more than
 * half of what he will open from there, at most four of them. When nothing stands out, that is just the first.
 */
internal fun LiveRow.lit(dock: List<String> = emptyList()): Set<String> {
    val here = slots.filterNotNull().map { it.key to it.ranked.p } + dock.mapNotNull { pkg -> p[pkg]?.let { pkg to it } }
    val half = here.sumOf { it.second } * LIT_SHARE
    if (half <= 0.0) return emptySet()
    var sum = 0.0
    val lit = LinkedHashSet<String>()
    for ((key, p) in here.sortedByDescending { it.second }) {
        if (sum >= half || lit.size == MOST_LIT || lit.isNotEmpty() && p < LIT_LEAST) break
        lit += key
        sum += p
    }
    return lit
}

private const val LIT_SHARE = .6
private const val MOST_LIT = 4
/** Below one in twenty he doesn't "probably want" an app. */
private const val LIT_LEAST = .05

/** Puts something at a point of its parent, read while laying out so an animated one costs no recomposition. */
private fun Modifier.placeAt(place: () -> Offset): Modifier = layout { m, c ->
    val p = m.measure(Constraints(maxWidth = c.maxWidth, maxHeight = c.maxHeight))
    layout(p.width, p.height) { val o = place(); p.place(o.x.roundToInt(), o.y.roundToInt()) }
}

@Composable
private fun Suggested(e: RowEntry, lit: Boolean, news: AppNews, held: Boolean, canCarry: Boolean, touch: HomeTouch, modifier: Modifier) {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    Box(
        modifier
            .holdable(
                onTap = { touch.open(e, bounds.value) },
                onHold = { haptics.longPress(); touch.hold(Held.App(e.app, bounds.value, entry = e)) },
                onCarry = if (canCarry) { at -> touch.carry(Carried(e.app, entry = e), at.x, at.y) } else null,
                onMove = { touch.carry(Carried(e.app, entry = e), it.x, it.y) },
                onDrop = { touch.letGo(land = true) },
                onCancel = { touch.letGo(land = false) },
            )
            .semantics {
                contentDescription = discWords(e.label, news.waiting)
                news.limit?.let { stateDescription = it.words }
            }
            .testTag("tile:${e.key}")
            .graphicsLayer { alpha = if (held) .4f else 1f },
        contentAlignment = Alignment.Center,
    ) { AppDisc(e.app, e, lit, news.limit, waiting = news.waiting > 0, touch, bounds.modifier) }
}
