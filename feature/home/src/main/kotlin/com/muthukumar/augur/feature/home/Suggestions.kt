package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Limit
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AppSign
import com.muthukumar.augur.core.design.faded
import com.muthukumar.augur.core.design.Ground
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.OnGround
import com.muthukumar.augur.core.design.rememberAppHue
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Text
import dev.tint.Tint
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val GAP = 7.dp
internal val TILE_RADIUS = 18.dp
private val TILE = RoundedCornerShape(TILE_RADIUS)

/** What a tile says besides its app. */
@Immutable
data class TileFacts(
    /** His own limit for the app: the tile fills up with it. */
    val limit: Limit? = null,
    /** How many minutes ago he left the app, when that is less than five. */
    val leftMin: Int? = null,
    /** Whether something waits in it. */
    val waiting: Int = 0,
)

/**
 * The apps Augur expects him to want, as solid tiles. Only the few he probably wants now are [lit] in their own
 * colour. When he comes home, the tiles slide to where they belong now; while he looks, nothing moves.
 */
@Composable
internal fun Suggestions(
    row: LiveRow?,
    layout: HomeLayout,
    facts: (RowEntry) -> TileFacts,
    carried: Carried?,
    canCarry: Boolean,
    touch: HomeTouch,
    modifier: Modifier = Modifier,
) {
    val lit = remember(row) { row?.lit().orEmpty() }
    val start = remember { booleanArrayOf(true) } // the first row of all is there at once
    OnGround {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val cellW = (maxWidth - GAP * (COLUMNS - 1)) / COLUMNS
            val cellH = cellW.coerceIn(64.dp, 82.dp)
            Box(
                Modifier.fillMaxWidth().height(cellH * layout.rowLines + GAP * (layout.rowLines - 1))
                    .semantics { contentDescription = "Suggested apps" }.testTag("suggestions"),
            ) {
                row?.slots?.take(layout.rowSlots)?.forEachIndexed { i, e ->
                    if (e != null) key(e.key) {
                        val place = with(LocalDensity.current) { Offset(((cellW + GAP) * (i % COLUMNS)).toPx(), ((cellH + GAP) * (i / COLUMNS)).toPx()) }
                        val at = remember { Animatable(place, Offset.VectorConverter) }
                        val shown = remember { Animatable(if (start[0]) 1f else 0f) }
                        val motion = Tint.motion
                        LaunchedEffect(place) { if (at.targetValue != place) at.animateTo(place, motion.page()) }
                        LaunchedEffect(Unit) { start[0] = false; shown.animateTo(1f, motion.page()) }
                        AppTile(
                            e, lit = e.key in lit, facts(e), held = carried?.entry?.key == e.key, canCarry, touch,
                            Modifier.placeAt { at.value }.size(cellW, cellH).graphicsLayer {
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
}

private const val COLUMNS = 4

/**
 * The apps in the row that are in colour: the likeliest ones that together make up more than half of what he will
 * open from it, at most four of them. When nothing stands out from the rest, that is just the first.
 */
internal fun LiveRow.lit(): Set<String> {
    val ranked = slots.filterNotNull().sortedByDescending { it.ranked.p }
    val half = ranked.sumOf { it.ranked.p } * LIT_SHARE
    if (half <= 0.0) return emptySet()
    var sum = 0.0
    val lit = LinkedHashSet<String>()
    for (e in ranked) {
        if (sum >= half || lit.size == MOST_LIT || lit.isNotEmpty() && e.ranked.p < LIT_LEAST) break
        lit += e.key
        sum += e.ranked.p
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
private fun AppTile(e: RowEntry, lit: Boolean, facts: TileFacts, held: Boolean, canCarry: Boolean, touch: HomeTouch, modifier: Modifier) {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    val hue = rememberAppHue(e.app.key) { touch.icon(e.app, it) }
    val label = tileLabel(facts)
    Box(
        modifier
            .then(bounds.modifier)
            .holdable(
                onTap = { touch.open(e, bounds.value) },
                onHold = { haptics.longPress(); touch.hold(Held.App(e.app, bounds.value, entry = e)) },
                onCarry = if (canCarry) { at -> touch.carry(Carried(e.app, entry = e), at.x, at.y) } else null,
                onMove = { touch.carry(Carried(e.app, entry = e), it.x, it.y) },
                onDrop = { touch.letGo(land = true) },
                onCancel = { touch.letGo(land = false) },
            )
            .semantics {
                contentDescription = tileWords(e.label, facts.waiting)
                facts.limit?.let { stateDescription = "Opened ${it.opens} of ${it.most} times today" }
            }
            .testTag("tile:${e.key}")
            .graphicsLayer { alpha = if (held) .4f else 1f }
            .clip(TILE),
    ) {
        Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val full = if (facts.limit?.let { it.over > 0 } == true) Grounds.over else if (lit) Grounds.lit(hue) else if (facts.limit != null) Grounds.quietFull() else Grounds.quiet()
            if (facts.limit == null) Face(e, full, lit, label, touch)
            else {
                // The same face twice: how it looks empty, and over it, up to where the tile is filled, how it looks full.
                val part by animateFloatAsState(facts.limit.part, Tint.motion.page(), label = "fill")
                Face(e, if (lit) Grounds.litEmpty(hue) else Grounds.quiet(), lit, label, touch)
                Face(e, full, lit, label, touch, Modifier.drawWithContent { clipRect(top = size.height * (1f - part)) { this@drawWithContent.drawContent() } })
            }
            if (facts.waiting > 0) Dot(full.ink, Modifier.align(Alignment.TopEnd).padding(9.dp))
        }
    }
}

/** A tile's app on its ground: the sign, and under it what there is to say. */
@Composable
private fun Face(e: RowEntry, ground: Ground, lit: Boolean, label: String?, touch: HomeTouch, modifier: Modifier = Modifier) {
    val color by animateColorAsState(ground.color, Tint.motion.page(), label = "ground")
    val ink by animateColorAsState(ground.ink, Tint.motion.page(), label = "ink")
    val up by animateDpAsState(if (label == null) 0.dp else (-9).dp, Tint.motion.page(), label = "up")
    Box(modifier.fillMaxSize().background(color), contentAlignment = Alignment.Center) {
        val size = 34.dp
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(0, up.roundToPx()) }) {
            // A person or a shortcut is its own picture; its app's colour is under it.
            if (e.shortcut != null) EntryIcon(e, 42.dp, touch)
            else AppSign(e.app.key, size, ink, load = { touch.sign(e.app, it) }) { AppIcon(e.app.key, 42.dp, Modifier.faded(if (lit) 0f else .8f)) { touch.icon(e.app, it) } }
        }
        AnimatedContent(label, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "label") {
            if (it != null) Text(it, style = Tint.type.label.copy(fontFeatureSettings = "tnum"), color = ink, maxLines = 1, align = TextAlign.Center)
        }
    }
}

/** How many of his opens are used, after a moment that says he was only just there. */
@Composable
private fun tileLabel(facts: TileFacts): String? {
    val count = facts.limit?.let { if (it.over > 0) "${it.over} over" else "${it.opens} of ${it.most}" }
    var recent by remember(facts.leftMin != null) { mutableStateOf(true) }
    LaunchedEffect(facts.leftMin != null) { delay(JUST_HERE_MS); recent = false }
    val left = facts.leftMin ?: return count
    return if (recent || count == null) "$left min ago" else count
}

private const val JUST_HERE_MS = 3_000L

/** Something waits here. Who it is, home says with their faces; how many doesn't matter. */
@Composable
internal fun Dot(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) = Box(modifier.size(8.dp).clip(CircleShape).background(color))

/** A suggested app's icon, or a shortcut's with its app in the corner. */
@Composable
internal fun EntryIcon(e: RowEntry, size: Dp, touch: HomeTouch, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        AppIcon(e.shortcut?.key ?: e.app.key, size) { touch.icon(e, it) }
        if (e.shortcut != null) {
            Box(Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).clip(CircleShape).background(Tint.colors.surface).padding(2.dp)) {
                AppIcon(e.app.key, size * .38f) { touch.icon(e.app, it) }
            }
        }
    }
}

internal fun tileWords(name: String, waiting: Int): String = when (waiting) {
    0 -> name
    1 -> "$name, 1 notification"
    else -> "$name, $waiting notifications"
}
