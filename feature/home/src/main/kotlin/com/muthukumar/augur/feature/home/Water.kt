package com.muthukumar.augur.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * What the discs are filled with. Its surface is never quite still: two slow waves run against each other, and the whole
 * of it ebbs a little, in every disc in its own time. It still sways when he comes home, as anything would that was just
 * picked up, and then calms down. Read it only while drawing.
 */
@Stable
internal class Water(private val time: State<Float>) {
    private var came = -CALMS

    fun picksUp() { came = time.value }

    /** 1 when he just came home, 0 once it is calm. */
    private fun sway(t: Float): Float = (1 - (t - came) / CALMS).coerceIn(0f, 1f).let { it * it }

    /**
     * The outline of the water in a disc around [center] that is [part] full, from its surface down, into [body]; the
     * surface alone, as far as the disc goes, into [line]. [own] tells the discs apart. The one [behind] is a second
     * wave that shows over the first.
     */
    fun shape(body: Path, line: Path?, center: Offset, radius: Float, part: Float, own: Float, behind: Boolean = false) {
        val t = time.value
        val level = center.y + radius - 2 * radius * part
        // Nearly empty or nearly full there is no room for a wave.
        val high = min(radius * HIGH * (1 + SWAY * sway(t)), radius * min(part, 1 - part))
        val ebb = high * .45f * sin(.75f * t + own)
        val way = if (behind) -1 else 1
        val lag = if (behind) 2.2f else 0f
        body.rewind()
        line?.rewind()
        var on = false
        for (i in 0..STEPS) {
            val x = i / STEPS.toFloat()
            val wave = .62f * sin(TURN * 1.05f * x - way * 1.6f * t + own + lag) + .38f * sin(TURN * 1.7f * x + way * 1.05f * t + 2 * own + lag)
            val at = Offset(center.x - radius + 2 * radius * x, level + ebb + high * wave - if (behind) high * .55f else 0f)
            if (i == 0) body.moveTo(at.x, at.y) else body.lineTo(at.x, at.y)
            if (line != null && (at - center).getDistanceSquared() < radius * radius) { if (on) line.lineTo(at.x, at.y) else line.moveTo(at.x, at.y); on = true }
        }
        body.lineTo(center.x + radius, center.y + radius)
        body.lineTo(center.x - radius, center.y + radius)
        body.close()
    }

    companion object {
        private const val STEPS = 28
        private const val TURN = 2 * PI.toFloat()
        /** How high the waves are, in parts of the disc's radius, and how much higher right after he comes home. */
        private const val HIGH = .075f
        private const val SWAY = 1.6f
        /** Seconds until it is calm again. */
        private const val CALMS = 3.5f
        val STILL = Water(mutableFloatStateOf(0f))
    }
}

/** Home's water: it moves while there is some ([on]) and home is in front, and sways with every [visit]. */
@Composable
internal fun rememberWater(on: Boolean, visit: Int): Water {
    // At this pace a wave moves less than a third of a pixel at a time.
    val time = rememberDrift(on, every = 30_000_000L)
    val water = remember(time) { Water(time) }
    LaunchedEffect(visit, on) { if (on) water.picksUp() }
    return water
}

internal val LocalWater = staticCompositionLocalOf { Water.STILL }
