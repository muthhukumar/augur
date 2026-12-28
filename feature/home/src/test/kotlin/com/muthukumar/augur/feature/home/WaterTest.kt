package com.muthukumar.augur.feature.home

import android.hardware.SensorManager
import android.view.Surface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Accelerometer tilt, slosh settling, and volume-preserving tank level math. */
class WaterTest {
    private val g = SensorManager.GRAVITY_EARTH
    private val dt = .02f

    private fun feed(slosh: Slosh, x: Float, y: Float, z: Float, seconds: Float, stepDt: Float = dt, rotation: Int = Surface.ROTATION_0) {
        val steps = (seconds / stepDt).toInt()
        repeat(steps) { slosh.step(x, y, z, stepDt, rotation) }
    }

    private fun angleDiff(a: Float, b: Float): Float = abs(wrapAngle(a - b))

    @Test fun `upright at rest stays still and level`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        feed(slosh, 0f, g, 0f, 2f)
        assertEquals(0f, slosh.angle, 1e-4f)
        assertEquals(0f, slosh.velocity, 1e-4f)
        assertEquals(0f, slosh.shake, 1e-4f)
    }

    @Test fun `tilt keeps the surface level in world space across angles`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)

        // Right edge down by 45 degrees -> gravity in screen coords points down-and-right (+PI/4).
        val s = g * sin(PI / 4).toFloat()
        val c = g * cos(PI / 4).toFloat()
        feed(slosh, -s, c, 0f, 4.5f)
        assertEquals(0f, angleDiff(slosh.angle, (PI / 4).toFloat()), .02f)
        assertEquals(0f, slosh.shake, .01f)

        // Right edge down by 90 degrees -> gravity points right (+PI/2).
        feed(slosh, -g, 0f, 0f, 2.5f)
        assertEquals(0f, angleDiff(slosh.angle, (PI / 2).toFloat()), .02f)

        // Left edge down by 45 degrees -> gravity points down-and-left (-PI/4).
        feed(slosh, s, c, 0f, 2.5f)
        assertEquals(0f, angleDiff(slosh.angle, (-PI / 4).toFloat()), .02f)

        // Upside down -> gravity points up (PI).
        feed(slosh, 0f, -g, 0f, 3f)
        assertEquals(0f, angleDiff(slosh.angle, PI.toFloat()), .02f)
    }

    @Test fun `crossing straight upside down takes the short way around`() {
        val slosh = Slosh()
        slosh.step(-1f, -g, 0f, 0f)
        assertTrue(slosh.angle > 2.9f)
        // Cross from +174 deg to -174 deg across +/-180 deg.
        feed(slosh, 1f, -g, 0f, .8f)
        assertTrue("angle should stay near upside down, was ${slosh.angle}", abs(slosh.angle) > 2.8f)
    }

    @Test fun `laying the phone flat levels water that was tilted`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        feed(slosh, -g, 0f, 0f, 3f)
        assertEquals(0f, angleDiff(slosh.angle, (PI / 2).toFloat()), .02f)
        feed(slosh, 0f, 0f, g, 3f)
        assertEquals(0f, slosh.angle, .005f)
        assertEquals(0f, slosh.velocity, .01f)
    }

    @Test fun `display rotation remaps sensor axes to screen down`() {
        val rot0 = Slosh()
        rot0.step(0f, g, 0f, 0f, Surface.ROTATION_0)
        assertEquals(0f, rot0.angle, 1e-4f)

        // ROTATION_90 (natural top points left): upright normal force is +X_s.
        val rot90 = Slosh()
        rot90.step(g, 0f, 0f, 0f, Surface.ROTATION_90)
        assertEquals(0f, rot90.angle, 1e-4f)
        // Tilt display right edge down (natural bottom edge -Y_s down -> normal force +Y_s).
        feed(rot90, 0f, g, 0f, 3f, rotation = Surface.ROTATION_90)
        assertEquals(0f, angleDiff(rot90.angle, (PI / 2).toFloat()), .02f)

        // ROTATION_180 (upside down): upright normal force is -Y_s.
        val rot180 = Slosh()
        rot180.step(0f, -g, 0f, 0f, Surface.ROTATION_180)
        assertEquals(0f, rot180.angle, 1e-4f)
        // Tilt display right edge down (natural left -X_s down -> normal force +X_s).
        feed(rot180, g, 0f, 0f, 3f, rotation = Surface.ROTATION_180)
        assertEquals(0f, angleDiff(rot180.angle, (PI / 2).toFloat()), .02f)

        // ROTATION_270 (natural top points right): upright normal force is -X_s.
        val rot270 = Slosh()
        rot270.step(-g, 0f, 0f, 0f, Surface.ROTATION_270)
        assertEquals(0f, rot270.angle, 1e-4f)
        // Tilt display right edge down (natural top +Y_s down -> normal force -Y_s).
        feed(rot270, 0f, -g, 0f, 3f, rotation = Surface.ROTATION_270)
        assertEquals(0f, angleDiff(rot270.angle, (PI / 2).toFloat()), .02f)

        // Switching rotation while upright in landscape keeps water level with no splash.
        val live = Slosh()
        live.step(g, 0f, 0f, 0f, Surface.ROTATION_0)
        live.step(g, 0f, 0f, dt, Surface.ROTATION_90)
        assertEquals(0f, live.angle, 1e-4f)
        assertEquals(0f, live.velocity, 1e-4f)
        assertEquals(0f, live.shake, 1e-4f)
    }

    @Test fun `near-flat roll scales tilt smoothly regardless of sample rate`() {
        val gx = -1.5f // slight right-edge tilt (~8.8 deg), inside FLAT_MIN..FLAT_FULL
        val gz = kotlin.math.sqrt(g * g - gx * gx)

        val hz50 = Slosh()
        hz50.step(0f, 0f, g, 0f)
        feed(hz50, gx, 0f, gz, 3f, stepDt = .02f)

        val hz15 = Slosh()
        hz15.step(0f, 0f, g, 0f)
        feed(hz15, gx, 0f, gz, 3f, stepDt = 1f / 15f)

        // Must stay gently tilted rather than chasing 90 degrees, and match across sample rates.
        assertTrue("expected gentle tilt, was ${hz50.angle}", hz50.angle in .05f..0.4f)
        assertEquals(hz50.angle, hz15.angle, .02f)
    }

    @Test fun `near-flat negative y pocket holds steady instead of flipping sideways on noise`() {
        val slosh = Slosh()
        slosh.step(0f, 0f, g, 0f)
        val gz = kotlin.math.sqrt(g * g - 1.85f * 1.85f)
        repeat(80) { i ->
            val rawX = if (i % 2 == 0) .05f else -.05f
            slosh.step(rawX, -1.85f, gz, dt)
            assertTrue("expected no sideways flip, was ${slosh.angle}", abs(slosh.angle) < .2f)
        }
    }

    @Test fun `rotation changes preserve world angle and velocity across full ring`() {
        val slosh = Slosh()
        slosh.step(g, 0f, 0f, 0f, Surface.ROTATION_0)
        val beforeVel = slosh.velocity
        slosh.step(g, 0f, 0f, 0f, Surface.ROTATION_90)
        assertEquals(0f, slosh.angle, 1e-4f)
        assertEquals(beforeVel, slosh.velocity, 1e-4f)
        slosh.step(g, 0f, 0f, 0f, Surface.ROTATION_180)
        assertEquals(0f, angleDiff(slosh.angle, (PI / 2).toFloat()), 1e-4f)
        slosh.step(g, 0f, 0f, 0f, Surface.ROTATION_270)
        assertEquals(0f, angleDiff(slosh.angle, PI.toFloat()), 1e-4f)
        slosh.step(g, 0f, 0f, 0f, Surface.ROTATION_0)
        assertEquals(0f, angleDiff(slosh.angle, (-PI / 2).toFloat()), 1e-4f)
        slosh.step(g, 0f, 0f, 0f, Surface.ROTATION_270)
        assertEquals(0f, angleDiff(slosh.angle, PI.toFloat()), 1e-4f)
    }

    @Test fun `huge dt matches clamped MAX_DT step and tilted shake settles to tilt`() {
        val huge = Slosh()
        val clamped = Slosh()
        huge.step(0f, g, 0f, 0f)
        clamped.step(0f, g, 0f, 0f)
        huge.step(18f, g, 0f, 100f)
        clamped.step(18f, g, 0f, .05f)
        assertEquals(clamped.angle, huge.angle, 1e-5f)
        assertEquals(clamped.velocity, huge.velocity, 1e-5f)
        assertEquals(clamped.shake, huge.shake, 1e-5f)

        val s = g * sin(PI / 4).toFloat()
        val c = g * cos(PI / 4).toFloat()
        val tilted = Slosh()
        tilted.step(-s, c, 0f, 0f)
        feed(tilted, -s + 14f, c, 0f, .1f)
        assertTrue(tilted.shake > .2f)
        feed(tilted, -s, c, 0f, 6f)
        assertEquals(0f, angleDiff(tilted.angle, (PI / 4).toFloat()), .005f)
        assertEquals(0f, tilted.velocity, .01f)
        assertEquals(0f, tilted.shake, .01f)
    }

    @Test fun `upside-down seed stays strictly in negative pi to pi`() {
        val slosh = Slosh()
        slosh.step(0f, -g, 0f, 0f)
        assertEquals(PI.toFloat(), slosh.angle, 1e-5f)
    }

    @Test fun `flat phone stays steady without jittering`() {
        val slosh = Slosh()
        slosh.step(0f, 0f, g, 0f)
        feed(slosh, .08f, -.05f, g, 2f)
        assertEquals(0f, slosh.angle, 1e-4f)
        assertEquals(0f, slosh.shake, 1e-4f)
    }

    @Test fun `shoving right sends water toward the left wall`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        // Accelerating right adds +X to the accelerometer reading; water lags toward -x (negative angle).
        feed(slosh, 15f, g, 0f, .08f)
        assertTrue("expected negative angle, was ${slosh.angle}", slosh.angle < -.05f)
        assertTrue("expected shake energy, was ${slosh.shake}", slosh.shake > .2f)
    }

    @Test fun `horizontal shake sloshes both ways and settles back to level`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        var minAngle = 0f
        var maxAngle = 0f
        var peakShake = 0f
        for (i in 0 until 40) {
            val ax = 18f * sin(2f * PI.toFloat() * 2f * i * dt)
            slosh.step(ax, g, 0f, dt)
            minAngle = minOf(minAngle, slosh.angle)
            maxAngle = maxOf(maxAngle, slosh.angle)
            peakShake = maxOf(peakShake, slosh.shake)
        }
        assertTrue("expected swing left, min was $minAngle", minAngle < -.15f)
        assertTrue("expected swing right, max was $maxAngle", maxAngle > .15f)
        assertTrue("expected raised ripples, peak shake was $peakShake", peakShake > .5f)

        // Hold still and confirm it settles completely.
        feed(slosh, 0f, g, 0f, 6f)
        assertEquals(0f, slosh.angle, .003f)
        assertEquals(0f, slosh.velocity, .01f)
        assertEquals(0f, slosh.shake, .01f)
    }

    @Test fun `vertical shake lifts ripples and settles`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        var peakShake = 0f
        for (i in 0 until 30) {
            val ay = g + 14f * sin(2f * PI.toFloat() * 2.5f * i * dt)
            slosh.step(0f, ay, 0f, dt)
            peakShake = maxOf(peakShake, slosh.shake)
        }
        assertTrue("expected vertical shake energy, was $peakShake", peakShake > .4f)
        assertTrue("vertical shake should stay upright, angle was ${slosh.angle}", abs(slosh.angle) < .05f)
        feed(slosh, 0f, g, 0f, 6f)
        assertEquals(0f, slosh.shake, .01f)
    }

    @Test fun `tilt lags then overshoots instead of following directly`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        val s = g * sin(PI / 4).toFloat()
        val c = g * cos(PI / 4).toFloat()
        slosh.step(-s, c, 0f, dt)
        assertTrue("water should lag behind a sudden tilt, was ${slosh.angle}", abs(slosh.angle) < .1f)
        var peak = 0f
        repeat(300) {
            slosh.step(-s, c, 0f, dt)
            peak = maxOf(peak, slosh.angle)
        }
        assertTrue("expected slosh past 45 deg, peak was $peak", peak > (PI / 4).toFloat() + .15f)
        assertEquals((PI / 4).toFloat(), slosh.angle, .02f)
    }

    @Test fun `shove climbs the trailing wall, swings past level, and settles`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        feed(slosh, 15f, g, 0f, .08f)
        assertTrue("expected water toward the left, was ${slosh.angle}", slosh.angle < -.05f)
        val crest = slosh.wave.take(4).maxOf { -it }
        assertTrue("expected water piled on the left wall, wave was ${slosh.wave.toList()}", crest > .02f)
        var swingBack = -1f
        repeat(250) {
            slosh.step(0f, g, 0f, dt)
            swingBack = maxOf(swingBack, slosh.angle)
        }
        assertTrue("expected water to swing back past level, max was $swingBack", swingBack > .05f)
        feed(slosh, 0f, g, 0f, 6f)
        assertEquals(0f, slosh.angle, .003f)
        assertEquals(0f, slosh.velocity, .01f)
    }

    @Test fun `shaking moves the simulated free surface and it settles flat`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        var peakWave = 0f
        for (i in 0 until 40) {
            val ax = 18f * sin(2f * PI.toFloat() * 2f * i * dt)
            slosh.step(ax, g, 0f, dt)
            peakWave = maxOf(peakWave, slosh.wave.maxOf { abs(it) })
            assertEquals("wave should stay zero-mean", 0f, slosh.wave.average().toFloat(), .001f)
        }
        assertTrue("expected a moving surface, peak wave was $peakWave", peakWave > .15f)
        feed(slosh, 0f, g, 0f, 6f)
        assertTrue("expected waves to settle, was ${slosh.wave.maxOf { abs(it) }}", slosh.wave.maxOf { abs(it) } < .01f)

        val vertical = Slosh()
        vertical.step(0f, g, 0f, 0f)
        var vWave = 0f
        for (i in 0 until 30) {
            val ay = g + 14f * sin(2f * PI.toFloat() * 2.5f * i * dt)
            vertical.step(0f, ay, 0f, dt)
            vWave = maxOf(vWave, vertical.wave.maxOf { abs(it) })
        }
        assertTrue("expected vertical shake ripples, was $vWave", vWave > .05f)
        assertTrue("vertical shake should stay upright, was ${vertical.angle}", abs(vertical.angle) < .05f)
        feed(vertical, 0f, g, 0f, 6f)
        assertTrue(vertical.wave.maxOf { abs(it) } < .01f)
    }

    @Test fun `pause clears motion and re-seeds on resume`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        feed(slosh, 16f, g, 0f, .12f)
        assertTrue(slosh.shake > 0f)
        slosh.pause()
        assertEquals(0f, slosh.angle, 0f)
        assertEquals(0f, slosh.velocity, 0f)
        assertEquals(0f, slosh.shake, 0f)
        assertTrue(slosh.wave.all { it == 0f })
        // First sample after pause snaps straight to the new resting orientation.
        slosh.step(-g, 0f, 0f, 0f)
        assertEquals(0f, angleDiff(slosh.angle, (PI / 2).toFloat()), 1e-4f)
        assertEquals(0f, slosh.velocity, 0f)
    }

    @Test fun `non-finite samples and bad dt are ignored safely`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        slosh.step(Float.NaN, g, 0f, dt)
        slosh.step(Float.POSITIVE_INFINITY, g, 0f, dt)
        slosh.step(10f, g, 0f, Float.NaN)
        slosh.step(10f, g, 0f, -1f)
        assertEquals(0f, slosh.angle, 0f)
        assertEquals(0f, slosh.shake, 0f)
        // Huge dt is clamped rather than blowing up.
        slosh.step(20f, g, 0f, 100f)
        assertTrue(slosh.angle.isFinite() && slosh.velocity.isFinite() && slosh.shake.isFinite())
        assertTrue(slosh.wave.all { it.isFinite() })
    }

    @Test fun `tankLevel preserves area at every angle and fill`() {
        val sizes = listOf(400f to 160f, 120f to 120f, 160f to 360f)
        val nx = 200
        val ny = 100
        val angles = listOf(0, 1, 15, 30, 45, 60, 89, 90, 135, 180, -45, -90)
        val parts = listOf(-.1f, 0f, .05f, .15f, .3f, .5f, .7f, .85f, .95f, 1f, 1.2f)
        for ((w, h) in sizes) {
            for (deg in angles) {
                val rad = deg * PI.toFloat() / 180f
                val dx = sin(rad)
                val dy = cos(rad)
                for (part in parts) {
                    val expected = part.coerceIn(0f, 1f)
                    val d = tankLevel(w, h, abs(dx), abs(dy), part)
                    var inside = 0
                    for (ix in 0 until nx) {
                        val x = (ix + .5f) / nx * w - w * .5f
                        for (iy in 0 until ny) {
                            val y = (iy + .5f) / ny * h - h * .5f
                            if (dx * x + dy * y >= d) inside++
                        }
                    }
                    val actual = inside.toFloat() / (nx * ny)
                    assertEquals("w=$w h=$h deg=$deg part=$part", expected, actual, .008f)
                }
            }
        }
        assertEquals(0f, tankLevel(0f, 0f, 0f, 1f, .5f), 0f)
    }

    @Test fun `combined tilt and lateral shake kicks along tilted surface`() {
        val slosh = Slosh()
        // Resting right-edge-down at 90 deg (+PI/2): surface tangent points up (+Y_s / -y screen).
        slosh.step(-g, 0f, 0f, 0f)
        assertEquals(0f, angleDiff(slosh.angle, (PI / 2).toFloat()), 1e-4f)
        // Accelerating device upward (+Y_s) lags water downward (smaller angle than +PI/2).
        feed(slosh, -g, 15f, 0f, .08f)
        assertTrue("expected angle below PI/2, was ${slosh.angle}", slosh.angle < (PI / 2).toFloat() - .05f)
    }

    @Test fun `wrapAngle stays in negative pi to pi`() {
        assertEquals(0f, wrapAngle(0f), 1e-5f)
        assertEquals(PI.toFloat(), wrapAngle(PI.toFloat()), 1e-5f)
        assertEquals(PI.toFloat(), wrapAngle(-PI.toFloat()), 1e-5f)
        assertEquals(-PI.toFloat() / 2f, wrapAngle(3f * PI.toFloat() / 2f), 1e-5f)
        assertEquals(PI.toFloat() / 2f, wrapAngle(-3f * PI.toFloat() / 2f), 1e-5f)
    }
}
