package com.muthukumar.augur.feature.home

import android.hardware.SensorManager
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

    private fun feed(slosh: Slosh, x: Float, y: Float, z: Float, seconds: Float) {
        val steps = (seconds / dt).toInt()
        repeat(steps) { slosh.step(x, y, z, dt) }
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

    @Test fun `pause clears motion and re-seeds on resume`() {
        val slosh = Slosh()
        slosh.step(0f, g, 0f, 0f)
        feed(slosh, 16f, g, 0f, .12f)
        assertTrue(slosh.shake > 0f)
        slosh.pause()
        assertEquals(0f, slosh.angle, 0f)
        assertEquals(0f, slosh.velocity, 0f)
        assertEquals(0f, slosh.shake, 0f)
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
    }

    @Test fun `tankLevel preserves area at every angle and fill`() {
        val w = 400f
        val h = 160f
        val nx = 200
        val ny = 100
        val angles = listOf(0, 15, 30, 45, 60, 90, 135, 180, -45, -90)
        val parts = listOf(0f, .05f, .15f, .3f, .5f, .7f, .85f, .95f, 1f)
        for (deg in angles) {
            val rad = deg * PI.toFloat() / 180f
            val dx = sin(rad)
            val dy = cos(rad)
            for (part in parts) {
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
                assertEquals("deg=$deg part=$part", part, actual, .006f)
            }
        }
    }

    @Test fun `wrapAngle stays in negative pi to pi`() {
        assertEquals(0f, wrapAngle(0f), 1e-5f)
        assertEquals(PI.toFloat(), wrapAngle(PI.toFloat()), 1e-5f)
        assertEquals(PI.toFloat(), wrapAngle(-PI.toFloat()), 1e-5f)
        assertEquals(-PI.toFloat() / 2f, wrapAngle(3f * PI.toFloat() / 2f), 1e-5f)
        assertEquals(PI.toFloat() / 2f, wrapAngle(-3f * PI.toFloat() / 2f), 1e-5f)
    }
}
