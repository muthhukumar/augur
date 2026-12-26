package com.muthukumar.augur.core.design

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.tint.Tint
import dev.tint.oklch

/**
 * The sheet of clear glass home's parts stand on, lit from the top left, so the wallpaper stays the picture. Over a
 * light wallpaper it is whiter: the signs on it are dark there.
 */
@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val dark = Tint.colors.isDark
    val dim = if (dark) Color(0xFF061611).copy(alpha = .28f) else Color.White.copy(alpha = .3f)
    val shine = if (dark) 1f else 1.6f
    fun white(part: Float) = Color.White.copy(alpha = part * shine)
    return clip(shape)
        .drawWithCache {
            val light = Brush.linearGradient(0f to white(.2f), .52f to white(.055f), 1f to white(.09f), start = Offset.Zero, end = Offset(size.height * .47f, size.height))
            onDrawBehind { drawRect(dim); drawRect(light) }
        }
        .border(1.dp, Brush.verticalGradient(0f to white(.4f), .12f to white(.18f), 1f to white(.15f)), shape)
}

/** What lies in the glass: the way into search, the name of who to call. */
@Composable
fun wellColor(): Color = Tint.colors.ink.copy(alpha = if (Tint.colors.isDark) .13f else .09f)

/** The disc an app stands on: its colour from [hi] down to [low], and the sign on it. */
@Immutable
data class Disc(val hi: Color, val low: Color, val ink: Color) {
    companion object {
        /** In the app's own [hue]; a black, white or grey app gets a light disc on [dark] glass and a dark one on light. */
        fun of(hue: Float?, dark: Boolean): Disc = when {
            hue == null && dark -> Disc(oklch(.9f, .004f, 95f), oklch(.76f, .006f, 95f), oklch(.2f, .01f, 160f))
            hue == null -> Disc(oklch(.42f, .006f, 95f), oklch(.25f, .006f, 95f), oklch(.98f, .004f, 95f))
            else -> Disc(oklch(.8f, .135f, hue).copy(alpha = .95f), oklch(.63f, .175f, hue).copy(alpha = .92f), oklch(.995f, .01f, hue))
        }

        /** More than he wanted. */
        val over = Disc(oklch(.72f, .17f, 18f), oklch(.53f, .2f, 18f), oklch(.99f, .01f, 18f))
    }
}

/** A disc of glass with [radius] in the middle: light on its upper left, a bright edge at the top. */
fun DrawScope.glassDisc(hi: Color, low: Color, radius: Float) {
    val down = Offset(.42f * radius, .91f * radius)
    drawCircle(Brush.linearGradient(0f to hi, .6f to low, start = center - down, end = center + down), radius)
    val line = 1.dp.toPx()
    fun white(part: Float) = Color.White.copy(alpha = part * hi.alpha)
    drawCircle(Brush.verticalGradient(0f to white(.6f), .3f to white(.24f), 1f to white(.2f), startY = center.y - radius, endY = center.y + radius), radius - line / 2, style = Stroke(line))
}
