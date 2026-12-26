package com.muthukumar.augur.core.design

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.tint.Tint
import kotlin.math.sqrt

/**
 * When an app is opened: a bar for each hour of the day, the hour it is now in full colour. Heights
 * follow the square root of the count, so a quiet hour still shows next to a busy one. Give it a size.
 */
@Composable
fun HourBars(hours: List<Int>, now: Int, hue: Float?, modifier: Modifier = Modifier) {
    val c = Tint.colors
    val on = hue?.let { c.hue(it).accent } ?: c.ink
    val off = (hue?.let { c.hue(it).ink2 } ?: c.ink2).copy(alpha = .3f)
    Canvas(modifier.clearAndSetSemantics { }) {
        val most = sqrt((hours.maxOrNull() ?: 0).coerceAtLeast(1).toFloat())
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (hours.size - 1)) / hours.size
        hours.forEachIndexed { h, n ->
            val height = (sqrt(n.toFloat()) / most * size.height).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                if (h == now) on else off, Offset(h * (w + gap), size.height - height), Size(w, height), CornerRadius(minOf(w, 6.dp.toPx()) / 2),
            )
        }
    }
}
