package com.muthukumar.augur.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Brain
import com.muthukumar.augur.core.data.HomeZone
import dev.tint.Tint
import dev.tint.oklch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The sheet of glass your apps stand on, as a tank: the water in it is how much head you have left today, and it lies
 * behind the apps. No number: how full it is says enough. Without an answer from Ascend it is empty, and the glass is
 * only glass. Read it only while drawing.
 */
@Stable
internal class Tank(val water: Water, private val brain: State<Brain?>, private val shown: State<Float>, private val top: State<Color>, private val low: State<Color>, private val look: State<WaterLook>) {
    /** The highest part on that sheet. The layout says so. */
    var first by mutableStateOf<HomeZone?>(null)

    val part: Float get() = shown.value
    val colors: List<Color> get() = listOf(top.value, low.value)
    val strength: Float get() = look.value.strength
    val line: Color get() = look.value.line
    /** What TalkBack says: water can't be heard. */
    val said: String? get() = brain.value?.let(::said)
}

/** The water's colours: from [top] down to [low], as [strength] lets the glass through, with a [line] along the surface. */
internal data class WaterLook(val top: Color, val low: Color, val strength: Float, val line: Color) {
    companion object {
        /** On a light wallpaper the signs and names are dark, so the water is pale there, red or blue. */
        fun of(red: Boolean, dark: Boolean): WaterLook = when {
            dark && red -> WaterLook(oklch(.62f, .2f, 22f), oklch(.42f, .17f, 20f), .8f, Color.White.copy(alpha = .6f))
            dark -> WaterLook(oklch(.62f, .135f, 240f), oklch(.43f, .13f, 250f), .56f, Color.White.copy(alpha = .6f))
            red -> WaterLook(oklch(.82f, .1f, 22f), oklch(.72f, .15f, 20f), .7f, Color.White.copy(alpha = .95f))
            else -> WaterLook(oklch(.86f, .075f, 235f), oklch(.74f, .11f, 242f), .62f, Color.White.copy(alpha = .95f))
        }
    }
}

/** The tank with [brain] in it; the water goes from the level it had to the new one. */
@Composable
internal fun rememberTank(brain: Brain?, water: Water): Tank {
    val motion = Tint.motion
    val look = rememberUpdatedState(WaterLook.of(brain?.red == true, Tint.colors.isDark))
    val now = rememberUpdatedState(brain)
    val shown = animateFloatAsState((brain?.left ?: 0) / 100f, motion.page(), label = "level")
    val top = animateColorAsState(look.value.top, motion.page(), label = "top")
    val low = animateColorAsState(look.value.low, motion.page(), label = "low")
    return remember(water) { Tank(water, now, shown, top, low, look) }
}

/** The water in the sheet of glass that [zone] is the highest part of, when that is the tank. The waves are only drawn again, nothing is measured. */
@Composable
internal fun Modifier.holds(tank: Tank?, zone: HomeZone): Modifier = if (tank == null) this else semantics { if (tank.first == zone) tank.said?.let { contentDescription = it } }.drawWithCache {
    val part = tank.part
    if (part <= 0f || tank.first != zone) return@drawWithCache onDrawBehind { }
    val body = Path()
    val line = Path()
    val colors = tank.colors
    val edge = 8.dp.toPx()
    val fill = Brush.verticalGradient(colors, startY = size.height * (1 - part) - edge, endY = size.height)
    val back = colors.first()
    val stroke = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round)
    var lastAngle = 0f
    var lastBrush: Brush = fill
    onDrawBehind {
        val a = tank.water.angle
        if (a != lastAngle) {
            lastAngle = a
            lastBrush = if (a == 0f) fill else {
                val dx = sin(a)
                val dy = cos(a)
                val sMax = .5f * (abs(dx) * size.width + abs(dy) * size.height)
                val d = tankLevel(size.width, size.height, abs(dx), abs(dy), part)
                val startAt = d - edge
                Brush.linearGradient(colors, start = Offset(center.x + dx * startAt, center.y + dy * startAt), end = Offset(center.x + dx * sMax, center.y + dy * sMax))
            }
        }
        tank.water.fill(body, null, size, part, 5.dp.toPx(), 230.dp.toPx(), behind = true)
        drawPath(body, back, alpha = tank.strength * .38f)
        tank.water.fill(body, line, size, part, 5.dp.toPx(), 230.dp.toPx())
        drawPath(body, lastBrush, alpha = tank.strength)
        drawPath(line, tank.line, style = stroke)
    }
}

internal fun said(brain: Brain): String = "Brain capacity, ${brain.left} of 100 left" + if (brain.red) ". Red zone" else ""
