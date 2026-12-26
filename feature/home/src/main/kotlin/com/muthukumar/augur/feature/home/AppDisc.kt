package com.muthukumar.augur.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Limit
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AppSign
import com.muthukumar.augur.core.design.Disc
import com.muthukumar.augur.core.design.faded
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.Tint

/** The room an app takes on the glass, and how much of it its disc fills. */
internal val DISC_CELL = 50.dp
private const val DISC_PART = .88f

/**
 * One app on the glass, the same everywhere on home: a small sign, and under it a disc of the app's colour when he
 * probably wants it now ([lit]). With a daily [limit] the disc fills up from the bottom, past it it is crimson; no
 * numbers. It says nothing to TalkBack: what holds it does.
 */
@Composable
internal fun AppDisc(app: AppEntry, entry: RowEntry?, lit: Boolean, limit: Limit?, waiting: Boolean, touch: HomeTouch, modifier: Modifier = Modifier, size: Dp = DISC_CELL) {
    val c = Tint.colors
    val motion = Tint.motion
    val hue = rememberAppHue(app.key) { touch.icon(app, it) }
    val own = Disc.of(hue, c.isDark)
    val disc = when {
        limit != null && limit.over > 0 -> Disc.over
        lit -> own
        limit != null -> Disc(c.ink.copy(alpha = .4f), c.ink.copy(alpha = .28f), c.ink)
        else -> Disc(own.hi.copy(alpha = 0f), own.low.copy(alpha = 0f), c.ink.copy(alpha = SIGN_INK))
    }
    val hi by animateColorAsState(disc.hi, motion.page(), label = "hi")
    val low by animateColorAsState(disc.low, motion.page(), label = "low")
    val ink by animateColorAsState(disc.ink, motion.page(), label = "ink")
    val full by animateFloatAsState(limit?.part ?: 1f, motion.page(), label = "full")
    val rest = c.ink.copy(alpha = .13f)
    Box(
        modifier.size(size).clearAndSetSemantics { }.drawBehind {
            if (limit != null) drawCircle(rest, this.size.minDimension * DISC_PART / 2)
            if (hi.alpha > 0f) upTo(full) { colourDisc(hi, low) }
        },
        contentAlignment = Alignment.Center,
    ) {
        val sign = size * .42f
        // A person or a shortcut is its own picture.
        if (entry?.shortcut != null) EntryIcon(entry, size * .8f, touch)
        // The same sign twice: as it looks on what is still free, and over it, up to where the disc is filled.
        else if (limit != null && ink != c.ink) {
            Sign(app, sign, c.ink, lit, touch)
            Sign(app, sign, ink, lit, touch, Modifier.size(size).drawWithContent { upTo(full) { this@drawWithContent.drawContent() } })
        } else Sign(app, sign, ink, lit || limit != null, touch)
        // Something waits here. Who it is, home says with their faces; how many doesn't matter.
        if (waiting) Box(Modifier.align(Alignment.TopEnd).padding(size * .1f).size(8.dp).clip(CircleShape).background(if (lit) ink else c.ink))
    }
}

/** A sign nobody pointed at yet: there, but not the first thing seen. */
private const val SIGN_INK = .88f

@Composable
private fun Sign(app: AppEntry, size: Dp, ink: Color, lit: Boolean, touch: HomeTouch, modifier: Modifier = Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    AppSign(app.key, size, ink, load = { touch.sign(app, it) }) { AppIcon(app.key, size, Modifier.faded(if (lit) 0f else .8f)) { touch.icon(app, it) } }
}

/** Draws only what lies below [part] of the disc's height. */
private inline fun DrawScope.upTo(part: Float, draw: DrawScope.() -> Unit) {
    val r = size.minDimension * DISC_PART / 2
    if (part >= 1f) draw() else clipRect(top = center.y + r - 2 * r * part) { draw() }
}

/** A disc of glass in the app's colour: light on its upper left, a bright edge at the top. */
private fun DrawScope.colourDisc(hi: Color, low: Color) {
    val r = size.minDimension * DISC_PART / 2
    val down = Offset(.42f * r, .91f * r)
    drawCircle(Brush.linearGradient(0f to hi, .6f to low, start = center - down, end = center + down), r)
    val line = 1.dp.toPx()
    fun white(part: Float) = Color.White.copy(alpha = part * hi.alpha)
    drawCircle(Brush.verticalGradient(0f to white(.6f), .3f to white(.24f), 1f to white(.2f), startY = center.y - r, endY = center.y + r), r - line / 2, style = Stroke(line))
}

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

/** What TalkBack says about an app on the glass; [limit] in words, because a filled disc can't be heard. */
internal fun discWords(name: String, waiting: Int): String = when (waiting) {
    0 -> name
    1 -> "$name, 1 notification"
    else -> "$name, $waiting notifications"
}

internal val Limit.words: String get() = "Opened $opens of $most times today"
