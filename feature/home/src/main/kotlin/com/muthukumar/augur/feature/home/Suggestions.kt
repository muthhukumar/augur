package com.muthukumar.augur.feature.home

import androidx.compose.animation.VectorConverter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.HourBars
import com.muthukumar.augur.core.design.rememberAppHue
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.CountBadge
import dev.tint.Tint
import kotlin.math.roundToInt

private val GAP = 7.dp
private val TILE = RoundedCornerShape(22.dp)

/**
 * The apps Augur expects you to want, as tiles: the surer it is, the bigger the tile ([Mosaic]).
 * Coming home ([visit]) shows them in place at once. When something changes while you look, the tiles
 * that stay move to their new place and size, and new ones fade in.
 */
@Composable
internal fun Suggestions(
    row: LiveRow?,
    layout: HomeLayout,
    visit: Int,
    hour: Int,
    waiting: (String) -> Int,
    carried: Carried?,
    canCarry: Boolean,
    touch: HomeTouch,
    modifier: Modifier = Modifier,
) {
    val spots = remember(layout.rowLines, row?.sure) { Mosaic.spots(layout.rowLines, row?.sure == true) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // The first look of a visit is still; only what changes under your eyes moves.
        val opening = remember(visit) { booleanArrayOf(true) }
        SideEffect { opening[0] = false }
        val cellW = (maxWidth - GAP * (Mosaic.COLUMNS - 1)) / Mosaic.COLUMNS
        val cellH = cellW.coerceIn(64.dp, 84.dp)
        Box(
            Modifier.fillMaxWidth().height(cellH * layout.rowLines + GAP * (layout.rowLines - 1))
                .semantics { contentDescription = "Suggested apps" }.testTag("suggestions"),
        ) {
            spots.forEachIndexed { i, spot ->
                val e = row?.slots?.getOrNull(i)
                val place = with(LocalDensity.current) {
                    val x = ((cellW + GAP) * spot.col).toPx()
                    val y = ((cellH + GAP) * spot.row).toPx()
                    Rect(x, y, x + (cellW * spot.wide + GAP * (spot.wide - 1)).toPx(), y + (cellH * spot.high + GAP * (spot.high - 1)).toPx())
                }
                if (e == null) Box(Modifier.placeAt { place }.clip(TILE).background(Tint.colors.surface.copy(alpha = .35f)))
                else key(e.key) {
                    val at = remember(visit) { Animatable(place, Rect.VectorConverter) }
                    val shown = remember(visit) { Animatable(if (opening[0]) 1f else 0f) }
                    val motion = Tint.motion
                    LaunchedEffect(visit, place) { if (at.targetValue != place) at.animateTo(place, motion.page()) }
                    LaunchedEffect(visit) { shown.animateTo(1f, motion.page()) }
                    AppTile(
                        e, spot.size, layout.rowLabels, hour, waiting(e.app.pkg), held = carried?.entry?.key == e.key, canCarry, touch,
                        Modifier.placeAt { at.value }.graphicsLayer {
                            alpha = shown.value
                            scaleX = .94f + .06f * shown.value
                            scaleY = scaleX
                        },
                    )
                }
            }
        }
    }
}

/** Puts something at a rectangle of its parent, read while laying out so an animated one costs no recomposition. */
private fun Modifier.placeAt(place: () -> Rect): Modifier = layout { m, _ ->
    val r = place()
    val p = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(0), r.height.roundToInt().coerceAtLeast(0)))
    layout(p.width, p.height) { p.place(r.left.roundToInt(), r.top.roundToInt()) }
}

@Composable
private fun AppTile(
    e: RowEntry, size: TileSize, name: Boolean, hour: Int, waiting: Int, held: Boolean, canCarry: Boolean, touch: HomeTouch, modifier: Modifier,
) {
    val c = Tint.colors
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    val hue = rememberAppHue(e.app.key) { touch.icon(e.app, it) }
    val palette = hue?.let { c.hue(it) }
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
            .semantics { contentDescription = tileWords(e.label, waiting) }
            .testTag("tile:${e.key}")
            .graphicsLayer { alpha = if (held) .4f else 1f }
            .onWallpaper(TILE, palette?.surface ?: c.surface),
    ) {
        val ink = palette?.ink ?: c.ink
        Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            when (size) {
                TileSize.SMALL -> Column(
                    Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EntryIcon(e, if (name) 38.dp else 46.dp, waiting, touch)
                    if (name) Name(e.label, Tint.type.label.copy(fontSize = 12.sp, lineHeight = 14.sp), ink, 1, TextAlign.Center)
                }
                TileSize.WIDE -> Row(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp, if (name) Alignment.Start else Alignment.CenterHorizontally),
                ) {
                    EntryIcon(e, 44.dp, waiting, touch)
                    if (name) Name(e.label, Tint.type.rowStrong, ink, if (' ' in e.label) 2 else 1)
                }
                TileSize.LARGE -> Column(Modifier.fillMaxSize().padding(16.dp)) {
                    EntryIcon(e, 54.dp, waiting, touch)
                    Spacer(Modifier.weight(1f))
                    if (name) Name(e.label, Tint.type.cardTitle, ink, if (' ' in e.label) 2 else 1)
                    HourBars(e.hours, hour, hue, Modifier.padding(top = 8.dp).fillMaxWidth().height(26.dp))
                }
            }
        }
    }
}

/** An app's name: a long one gets a little smaller before it is cut. One word is never broken over two lines. */
@Composable
private fun Name(text: String, style: TextStyle, color: Color, lines: Int, align: TextAlign = TextAlign.Start) = BasicText(
    text, style = style.copy(color = color, textAlign = align), maxLines = lines, overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * .7f, maxFontSize = style.fontSize, stepSize = .5.sp),
)

/** A suggested app's icon, or a shortcut's with its app in the corner, and how many notifications wait in it. */
@Composable
internal fun EntryIcon(e: RowEntry, size: Dp, waiting: Int, touch: HomeTouch, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        AppIcon(e.shortcut?.key ?: e.app.key, size) { touch.icon(e, it) }
        if (e.shortcut != null) {
            Box(Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).clip(CircleShape).background(Tint.colors.surface).padding(2.dp)) {
                AppIcon(e.app.key, size * .38f) { touch.icon(e.app, it) }
            }
        }
        CountBadge(waiting, Modifier.align(Alignment.TopEnd).offset(6.dp, (-5).dp))
    }
}

internal fun tileWords(name: String, waiting: Int): String = when (waiting) {
    0 -> name
    1 -> "$name, 1 notification"
    else -> "$name, $waiting notifications"
}
