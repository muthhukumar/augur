package com.muthukumar.augur.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muthukumar.augur.core.context.Brain
import com.muthukumar.augur.core.data.HomeZone
import dev.tint.RollingText
import dev.tint.Tint
import dev.tint.oklch
import dev.tint.pressable
import kotlin.math.abs

/**
 * The sheet of glass your apps stand on, as a tank: the water in it is how much head you have left today, and it lies
 * behind the apps. Without a number from Ascend it is empty, and the glass is only glass. Read it only while drawing.
 */
@Stable
internal class Tank(val water: Water, private val target: State<Float>, private val shown: State<Float>, private val top: State<Color>, private val low: State<Color>, private val look: State<WaterLook>, private val place: Place) {
    /** Where it is: the highest part on that sheet, its height, and the parts its number may not cover. The layout says so. */
    @Stable
    class Place {
        var first by mutableStateOf<HomeZone?>(null)
        var height by mutableFloatStateOf(0f)
        var taken by mutableStateOf(emptyList<ClosedFloatingPointRange<Float>>())
    }

    val part: Float get() = shown.value
    val colors: List<Color> get() = listOf(top.value, low.value)
    val strength: Float get() = look.value.strength
    val line: Color get() = look.value.line
    fun isIn(zone: HomeZone): Boolean = place.first == zone

    fun stands(first: HomeZone?, height: Int, taken: List<ClosedFloatingPointRange<Float>>) {
        place.first = first
        place.height = height.toFloat()
        place.taken = taken
    }

    /** Takes the number along with the surface. On a long way up or down it is gone, so it never jumps over what is in between. */
    fun GraphicsLayerScope.carry() {
        translationY = numberAt(place.height * (1 - part), size.height, place.taken)
        alpha = 1f - ((abs(part - target.value) - .02f) / .06f).coerceIn(0f, 1f)
    }
}

/**
 * Where the top of the number goes: right above the [surface], all measured from the top of the glass. The callers and
 * the search bar reach to the edge, so what would cover one of the [taken] parts moves above it, or below the highest one.
 */
internal fun numberAt(surface: Float, height: Float, taken: List<ClosedFloatingPointRange<Float>>): Float =
    taken.sortedByDescending { it.start }.fold((surface - height).coerceAtLeast(0f)) { y, part ->
        if (y + height <= part.start || y >= part.endInclusive) y else if (part.start >= height) part.start - height else part.endInclusive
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
    val target = rememberUpdatedState((brain?.left ?: 0) / 100f)
    val shown = animateFloatAsState(target.value, motion.page(), label = "level")
    val top = animateColorAsState(look.value.top, motion.page(), label = "top")
    val low = animateColorAsState(look.value.low, motion.page(), label = "low")
    val place = remember { Tank.Place() }
    return remember(water) { Tank(water, target, shown, top, low, look, place) }
}

/** The water in the sheet of glass that [zone] is the highest part of, when that is the tank. The waves are only drawn again, nothing is measured. */
@Composable
internal fun Modifier.holds(tank: Tank?, zone: HomeZone): Modifier = if (tank == null) this else drawWithCache {
    val part = tank.part
    if (part <= 0f || !tank.isIn(zone)) return@drawWithCache onDrawBehind { }
    val body = Path()
    val line = Path()
    val fill = Brush.verticalGradient(tank.colors, startY = size.height * (1 - part) - 8.dp.toPx(), endY = size.height)
    val back = tank.colors.first()
    val stroke = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round)
    onDrawBehind {
        tank.water.fill(body, null, size, part, 5.dp.toPx(), 230.dp.toPx(), behind = true)
        drawPath(body, back, alpha = tank.strength * .38f)
        tank.water.fill(body, line, size, part, 5.dp.toPx(), 230.dp.toPx())
        drawPath(body, fill, alpha = tank.strength)
        drawPath(line, tank.line, style = stroke)
    }
}

/** Goes along with the surface of [tank]. */
internal fun Modifier.floatsOn(tank: Tank): Modifier = graphicsLayer { with(tank) { carry() } }

/** How much is left, small at the water's surface. A tap opens Ascend, growing out of it. */
@Composable
internal fun BrainNumber(brain: Brain, onOpen: (Rect?) -> Unit) {
    val bounds = rememberBounds()
    Box(
        bounds.modifier.pressable { onOpen(bounds.value) }.testTag("brain")
            .clearAndSetSemantics { contentDescription = said(brain); onClick("Open Ascend") { onOpen(bounds.value); true } }
            // More than the number feels the touch, but nothing of the apps beside it.
            .padding(start = 4.dp, end = 9.dp, top = 14.dp, bottom = 5.dp),
    ) { RollingText("${brain.left}", style = Tint.type.rowStrong.copy(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold).onWallpaper(), color = Tint.colors.ink) }
}

/** What TalkBack says: water can't be heard. */
internal fun said(brain: Brain): String = "Brain capacity, ${brain.left} of 100 left" + if (brain.red) ". Red zone" else ""
