package com.muthukumar.augur.feature.home

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * How movement moves water inside a jar, driven by the accelerometer (m/s² in natural device coordinates).
 * The sensor is only a force on the water: gravity and inertia decide where it goes. Tilt and shoves swing the
 * surface with momentum, splashes run along it as a simulated wave field, and both settle level again.
 */
internal class Slosh {
    private var forceX = 0f
    private var forceY = GRAVITY
    private var forceZ = 0f
    private var gravX = 0f
    private var gravY = GRAVITY
    private var gravZ = 0f
    private var lastRotation = Surface.ROTATION_0
    private var seeded = false
    private var target = 0f
    private var lastAt = 0f
    private var phase = 0f
    private val waveH = FloatArray(WAVE_POINTS)
    private val waveV = FloatArray(WAVE_POINTS)
    private val scratch = FloatArray(WAVE_POINTS)

    /**
     * Direction of apparent down in screen coordinates (+x right, +y down), from straight down toward the right edge
     * (counter-clockwise on screen, radians in (-PI, PI]).
     */
    var angle = 0f
        private set

    /** Angular velocity of the surface (rad/s). */
    var velocity = 0f
        private set

    /** Shake energy in 0..MAX_SHAKE, lifting the waves while shaken and fading back to 0. */
    var shake = 0f
        private set

    /** Moving height of the free surface across the container, from left (0) to right (1), always zero-mean. */
    val wave: FloatArray get() = waveH

    /** Drops velocity, shake, waves, and the cached gravity baseline (for example while paused). */
    fun pause() {
        seeded = false
        lastRotation = Surface.ROTATION_0
        target = 0f
        angle = 0f
        velocity = 0f
        shake = 0f
        lastAt = 0f
        phase = 0f
        waveH.fill(0f)
        waveV.fill(0f)
    }

    /**
     * Feeds one accelerometer sample ([rawX], [rawY], [rawZ] in m/s² in natural device coordinates) taken [dt] seconds
     * after the last, with the current display [rotation] (`Surface.ROTATION_*`).
     */
    fun step(rawX: Float, rawY: Float, rawZ: Float, dt: Float, rotation: Int = Surface.ROTATION_0) {
        if (!rawX.isFinite() || !rawY.isFinite() || !rawZ.isFinite() || !dt.isFinite()) return
        val rot = normalizeRotation(rotation)
        val dispX: Float
        val dispY: Float
        when (rot) {
            Surface.ROTATION_90 -> { dispX = -rawY; dispY = rawX }
            Surface.ROTATION_180 -> { dispX = -rawX; dispY = -rawY }
            Surface.ROTATION_270 -> { dispX = rawY; dispY = -rawX }
            else -> { dispX = rawX; dispY = rawY }
        }
        // Display +X points right and +Y points up; apparent gravity in screen space (+x right, +y down) is (-dispX, dispY).
        val fx = -dispX
        val fy = dispY
        val fz = rawZ
        if (!seeded) {
            forceX = fx
            forceY = fy
            forceZ = fz
            gravX = fx
            gravY = fy
            gravZ = fz
            lastRotation = rot
            seeded = true
            target = tiltTarget(forceX, forceY, 0f)
            angle = target
            velocity = 0f
            shake = 0f
            phase = 0f
            lastAt = forceX * cos(angle) - forceY * sin(angle)
            waveH.fill(0f)
            waveV.fill(0f)
            return
        }
        if (rot != lastRotation) {
            val delta = (rot - lastRotation) and 3
            repeat(delta) {
                val oldFx = forceX
                forceX = forceY
                forceY = -oldFx
                val oldGx = gravX
                gravX = gravY
                gravY = -oldGx
                target = wrapAngle(target + HALF_PI)
                angle = wrapAngle(angle + HALF_PI)
            }
            lastRotation = rot
        }
        if (dt <= 0f) return
        val clamped = dt.coerceAtMost(MAX_DT)

        // The sensor's reading is the force on the water (gravity plus the phone's own acceleration). A short filter
        // keeps sensor noise out without hiding a shove; a slower baseline separates the shake energy for splashes.
        val aF = clamped / (TAU_FORCE + clamped)
        forceX += (fx - forceX) * aF
        forceY += (fy - forceY) * aF
        forceZ += (fz - forceZ) * aF

        val mag = sqrt(fx * fx + fy * fy + fz * fz)
        val tau = if (abs(mag - GRAVITY) > SHAKE_G_GAP) TAU_SHAKE else TAU_TILT
        val aG = clamped / (tau + clamped)
        gravX += (fx - gravX) * aG
        gravY += (fy - gravY) * aG
        gravZ += (fz - gravZ) * aG
        val linX = fx - gravX
        val linY = fy - gravY
        val linZ = fz - gravZ
        val excess = (sqrt(linX * linX + linY * linY + linZ * linZ) - SHAKE_DEAD).coerceAtLeast(0f)

        // A downward shove can briefly reverse the measured vector; keep gravity's direction unless the phone really turned.
        val gInPlane = hypot(gravX, gravY)
        val opposed = gInPlane > FLAT_MIN && forceX * gravX + forceY * gravY <= 0f
        target = if (opposed) tiltTarget(gravX, gravY, target) else tiltTarget(forceX, forceY, target)

        // Push along the current surface: a sudden change climbs the trailing wall and starts a travelling wave.
        val at = forceX * cos(angle) - forceY * sin(angle)
        val dat = at - lastAt
        lastAt = at
        if (abs(dat) > 1e-4f) {
            val pushedRight = at > 0f
            var sum = 0f
            for (i in 0 until WAVE_POINTS) {
                val x = i / (WAVE_POINTS - 1).toFloat()
                val u = if (pushedRight) 1f - x else x
                val p = exp(-(u * u) / (IMPULSE_WIDTH * IMPULSE_WIDTH))
                scratch[i] = p
                sum += p
            }
            val mean = sum / WAVE_POINTS
            val k = -abs(dat) * IMPULSE_GAIN
            for (i in 0 until WAVE_POINTS) waveV[i] += k * (scratch[i] - mean)
        }

        phase += clamped
        val steps = ceil(clamped / SUB_DT).toInt().coerceAtLeast(1)
        val h = clamped / steps
        repeat(steps) {
            val err = wrapAngle(target - angle)
            val acc = OMEGA * OMEGA * err - 2f * ZETA * OMEGA * velocity
            velocity = (velocity + acc * h).coerceIn(-MAX_VEL, MAX_VEL)
            angle = wrapAngle(angle + velocity * h)

            var sumF = 0f
            for (i in 0 until WAVE_POINTS) {
                val x = i / (WAVE_POINTS - 1).toFloat()
                val u = 2f * x - 1f
                var f = -at * AT_FORCE * u * u * u - velocity * VEL_FORCE * u * u * u
                f += SPLASH_GAIN * excess * (sin(TURN * 2f * x + phase * 7f) + .5f * sin(TURN * 3f * x - phase * 5f))
                scratch[i] = f
                sumF += f
            }
            val meanF = sumF / WAVE_POINTS
            for (i in 0 until WAVE_POINTS) {
                val l = if (i == 0) waveH[1] else waveH[i - 1]
                val r = if (i == WAVE_POINTS - 1) waveH[WAVE_POINTS - 2] else waveH[i + 1]
                val lap = (l - 2f * waveH[i] + r) * INV_DX2
                val a = WAVE_SPEED * WAVE_SPEED * lap - WAVE_DAMP * waveV[i] + (scratch[i] - meanF)
                waveV[i] = (waveV[i] + a * h).coerceIn(-MAX_WAVE_V, MAX_WAVE_V)
            }
            var sumH = 0f
            var sumV = 0f
            for (i in 0 until WAVE_POINTS) {
                waveH[i] = (waveH[i] + waveV[i] * h).coerceIn(-MAX_WAVE, MAX_WAVE)
                sumH += waveH[i]
                sumV += waveV[i]
            }
            val meanH = sumH / WAVE_POINTS
            val meanV = sumV / WAVE_POINTS
            for (i in 0 until WAVE_POINTS) {
                waveH[i] -= meanH
                waveV[i] -= meanV
            }
        }
        shake = (shake * exp(-clamped / SHAKE_CALM) + excess * SHAKE_GAIN * clamped).coerceIn(0f, MAX_SHAKE)
        if (abs(wrapAngle(target - angle)) < SNAP_ANGLE && abs(velocity) < SNAP_VEL) {
            angle = target
            velocity = 0f
        }
        var maxH = 0f
        var maxV = 0f
        for (i in 0 until WAVE_POINTS) {
            val ah = abs(waveH[i])
            if (ah > maxH) maxH = ah
            val av = abs(waveV[i])
            if (av > maxV) maxV = av
        }
        if (maxH < SNAP_WAVE_H && maxV < SNAP_WAVE_V) {
            waveH.fill(0f)
            waveV.fill(0f)
        }
        if (angle == target && velocity == 0f && shake < SNAP_SHAKE) shake = 0f
    }

    private fun tiltTarget(gx: Float, gy: Float, fallback: Float): Float {
        val inPlane = hypot(gx, gy)
        if (inPlane >= FLAT_FULL) return wrapAngle(atan2(gx, gy))
        if (inPlane <= FLAT_MIN) return 0f
        // Blend in-plane gravity smoothly toward upright across the shallow zone so near-flat tilt scales authority
        // without snapping straight to 90 degrees or depending on sensor sample rate. Hold the previous target in
        // the tiny cancellation pocket where gy < 0 opposes the upright bias so small x noise cannot flip ±90°.
        val u = (inPlane - FLAT_MIN) / (FLAT_FULL - FLAT_MIN)
        val w = u * u * (3f - 2f * u)
        val bx = gx * w
        val by = gy * w + (1f - w) * FLAT_FULL
        if (hypot(bx, by) < MIN_BLEND_MAG) return fallback
        return wrapAngle(atan2(bx, by))
    }

    companion object {
        private const val GRAVITY = SensorManager.GRAVITY_EARTH
        private const val HALF_PI = (PI / 2.0).toFloat()
        private const val TURN = (2.0 * PI).toFloat()
        private const val MAX_DT = .05f
        private const val SUB_DT = .0125f
        private const val TAU_FORCE = .03f
        private const val TAU_TILT = .14f
        private const val TAU_SHAKE = .6f
        private const val SHAKE_G_GAP = 2.5f
        private const val FLAT_MIN = 1.2f
        private const val FLAT_FULL = 2.5f
        private const val MIN_BLEND_MAG = .5f
        private const val OMEGA = 6f
        private const val ZETA = .26f
        private const val MAX_VEL = 12f
        private const val SHAKE_DEAD = 1.2f
        private const val SHAKE_GAIN = .9f
        private const val SHAKE_CALM = 1.1f
        const val MAX_SHAKE = 1.5f
        private const val SNAP_ANGLE = .012f
        private const val SNAP_VEL = .12f
        private const val SNAP_SHAKE = .008f
        private const val SNAP_WAVE_H = .006f
        private const val SNAP_WAVE_V = .04f
        const val WAVE_POINTS = 17
        private val INV_DX2 = (WAVE_POINTS - 1).toFloat().let { it * it }
        private const val WAVE_SPEED = 1.3f
        private const val WAVE_DAMP = 1.6f
        private const val AT_FORCE = .05f
        private const val VEL_FORCE = .03f
        private const val IMPULSE_GAIN = .35f
        private const val IMPULSE_WIDTH = .22f
        private const val SPLASH_GAIN = 2.4f
        private const val MAX_WAVE = 2f
        private const val MAX_WAVE_V = 30f
    }
}

/** Wraps [angle] in radians into (-PI, PI]. */
internal fun wrapAngle(angle: Float): Float {
    val turn = (2.0 * PI).toFloat()
    var a = angle % turn
    if (a > PI.toFloat()) a -= turn
    if (a <= -PI.toFloat()) a += turn
    return a
}

private fun normalizeRotation(rotation: Int): Int = when (rotation) {
    Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270 -> rotation
    else -> Surface.ROTATION_0
}

/** Samples the moving free surface [wave] at [s] from left (0) to right (1). */
private fun waveAt(wave: FloatArray, s: Float): Float {
    if (wave.size < 2) return 0f
    val x = s.coerceIn(0f, 1f) * (wave.size - 1)
    val i = x.toInt().coerceAtMost(wave.size - 2)
    val f = x - i
    return wave[i] * (1f - f) + wave[i + 1] * f
}

/**
 * Signed offset from a rectangle's center along unit gravity direction ([absDx], [absDy]) so the fraction of the
 * rectangle deeper than that line equals [part] (0..1). Conserves the water volume at every angle.
 */
internal fun tankLevel(width: Float, height: Float, absDx: Float, absDy: Float, part: Float): Float {
    val p = part.coerceIn(0f, 1f)
    val u = absDx * width
    val v = absDy * height
    val p1 = min(u, v)
    val p2 = max(u, v)
    val sMax = (p1 + p2) * .5f
    if (p <= 0f) return sMax
    if (p >= 1f) return -sMax
    if (p2 <= 0f) return 0f
    val q = if (p <= .5f) p else 1f - p
    // Small corner triangle when q < p1 / (2 * p2); otherwise a trapezoid spanning the shorter projection.
    val t = if (p1 > 0f && q * 2f * p2 < p1) sqrt(2f * p1 * p2 * q) else q * p2 + p1 * .5f
    return if (p <= .5f) sMax - t else -sMax + t
}

/**
 * What the discs and tank are filled with. Its surface is never quite still: two slow waves run against each other,
 * the whole of it ebbs a little, and tilt or shaking turns and sloshes it like water in a jar before it settles.
 * It still sways when he comes home, as anything would that was just picked up, and then calms down. Read it only
 * while drawing.
 */
@Stable
internal class Water(
    private val time: State<Float>,
    private val tilt: State<Float> = ZERO,
    private val shakes: State<Float> = ZERO,
    private val waves: State<FloatArray> = NO_WAVE,
) {
    private var came = -CALMS

    /** Apparent gravity direction from straight down toward the right edge (counter-clockwise on screen, radians). */
    val angle: Float get() = tilt.value

    fun picksUp() { came = time.value }

    /** 1 when he just came home, 0 once it is calm; higher while the phone is shaken. */
    private fun sway(t: Float): Float = max((1 - (t - came) / CALMS).coerceIn(0f, 1f).let { it * it }, shakes.value)

    /**
     * The outline of the water in a disc around [center] that is [part] full, from its surface down, into [body]; the
     * surface alone, as far as the disc goes, into [line]. [own] tells the discs apart. The one [behind] is a second
     * wave that shows over the first.
     */
    fun shape(body: Path, line: Path?, center: Offset, radius: Float, part: Float, own: Float, behind: Boolean = false) {
        val p = part.coerceIn(0f, 1f)
        val t = time.value
        val a = tilt.value
        val field = waves.value
        val dx = sin(a)
        val dy = cos(a)
        val rx = dy
        val ry = -dx
        val level = radius * (1f - 2f * p)
        // Nearly empty or nearly full there is no room for a wave.
        val high = min(radius * HIGH * (1f + SWAY * sway(t)), radius * min(p, 1f - p))
        val ebb = high * .45f * sin(.75f * t + own)
        val way = if (behind) -1 else 1
        val lag = if (behind) 2.2f else 0f
        val back = if (behind) high * .55f else 0f
        body.rewind()
        line?.rewind()
        var on = false
        for (i in 0..STEPS) {
            val u = -radius + 2f * radius * i / STEPS
            val s = i / STEPS.toFloat()
            val ambient = .62f * sin(TURN * 1.05f * s - way * 1.6f * t + own + lag) + .38f * sin(TURN * 1.7f * s + way * 1.05f * t + 2 * own + lag)
            val wave = (waveAt(field, s) + .6f * ambient).coerceIn(-1f, 1f)
            val v = level + ebb + high * wave - back
            val px = center.x + rx * u + dx * v
            val py = center.y + ry * u + dy * v
            if (i == 0) body.moveTo(px, py) else body.lineTo(px, py)
            if (line != null) {
                val ox = px - center.x
                val oy = py - center.y
                if (ox * ox + oy * oy < radius * radius) {
                    if (on) line.lineTo(px, py) else line.moveTo(px, py)
                    on = true
                } else on = false
            }
        }
        body.lineTo(center.x + rx * radius + dx * radius, center.y + ry * radius + dy * radius)
        body.lineTo(center.x - rx * radius + dx * radius, center.y - ry * radius + dy * radius)
        body.close()
    }

    /**
     * The same water in a rectangle of [size] that is [part] full, for the sheet of glass and square icons: its
     * outline into [body], its surface into [line]. A wave is [high] and [long] here, however wide the container is.
     */
    fun fill(body: Path, line: Path?, size: Size, part: Float, high: Float, long: Float, behind: Boolean = false, steps: Int = TANK_STEPS) {
        val p = part.coerceIn(0f, 1f)
        val t = time.value
        val a = tilt.value
        val field = waves.value
        val dx = sin(a)
        val dy = cos(a)
        val rx = dy
        val ry = -dx
        val cx = size.width * .5f
        val cy = size.height * .5f
        val sMax = .5f * (abs(dx) * size.width + abs(dy) * size.height)
        val rMax = .5f * (abs(rx) * size.width + abs(ry) * size.height)
        val d = tankLevel(size.width, size.height, abs(dx), abs(dy), p)
        val span = 2f * rMax
        val room = (sMax - abs(d)).coerceAtLeast(0f)
        val h = min(high * (1f + SWAY * sway(t)), room)
        val level = d + h * .3f * sin(.75f * t) - if (behind) h * .9f else 0f
        val way = if (behind) -1 else 1
        val lag = if (behind) 2.2f else 0f
        val deep = sMax + h * 2f + 2f
        val count = steps.coerceAtLeast(1)
        body.rewind()
        line?.rewind()
        for (i in 0..count) {
            val u = -rMax + span * i / count
            val k = TURN * (u + cx) / long
            val ambient = .62f * sin(k - way * 1.3f * t + .6f + lag) + .38f * sin(1.7f * k + way * .9f * t + 1.2f + 2 * lag)
            val wave = (waveAt(field, i / count.toFloat()) + .6f * ambient).coerceIn(-1f, 1f)
            val v = level + h * wave
            val px = cx + rx * u + dx * v
            val py = cy + ry * u + dy * v
            if (i == 0) { body.moveTo(px, py); line?.moveTo(px, py) } else { body.lineTo(px, py); line?.lineTo(px, py) }
        }
        body.lineTo(cx + rx * rMax + dx * deep, cy + ry * rMax + dy * deep)
        body.lineTo(cx - rx * rMax + dx * deep, cy - ry * rMax + dy * deep)
        body.close()
    }

    companion object {
        private const val STEPS = 28
        private const val TANK_STEPS = 60
        private const val TURN = 2 * PI.toFloat()
        /** How high the waves are, in parts of the disc's radius, and how much higher right after he comes home. */
        private const val HIGH = .075f
        private const val SWAY = 1.6f
        /** Seconds until it is calm again. */
        private const val CALMS = 3.5f
        private val ZERO = mutableFloatStateOf(0f)
        private val NO_WAVE: State<FloatArray> = mutableStateOf(FloatArray(0))
        val STILL = Water(mutableFloatStateOf(0f))
    }
}

private class SloshState(val angle: State<Float>, val shake: State<Float>, val wave: State<FloatArray>)

/** Home's water: it moves while there is some ([on]) and home is in front, responds to tilt and shaking, and sways with every [visit]. */
@Composable
internal fun rememberWater(on: Boolean, visit: Int): Water {
    // At this pace a wave moves less than a third of a pixel at a time.
    val time = rememberDrift(on, every = 30_000_000L)
    val motion = rememberSlosh(on)
    val water = remember(time, motion) { Water(time, motion.angle, motion.shake, motion.wave) }
    // With animations off it would stay as it is while it sways.
    LaunchedEffect(visit, on) { if (on && currentCoroutineContext()[MotionDurationScale]?.scaleFactor != 0f) water.picksUp() }
    return water
}

private const val ANGLE_EPS = .001f
private const val SHAKE_EPS = .004f
private const val WAVE_EPS = .0015f

/** Watches the accelerometer while [on], home is resumed, and animations are enabled. */
@Composable
private fun rememberSlosh(on: Boolean): SloshState {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val angle = remember { mutableFloatStateOf(0f) }
    val shake = remember { mutableFloatStateOf(0f) }
    val wave = remember { mutableStateOf(FloatArray(Slosh.WAVE_POINTS)) }
    val state = remember(angle, shake, wave) { SloshState(angle, shake, wave) }
    val slosh = remember { Slosh() }
    LaunchedEffect(on, lifecycle, view) {
        if (!on) return@LaunchedEffect
        val motionScale = currentCoroutineContext()[MotionDurationScale]
        snapshotFlow { (motionScale?.scaleFactor ?: 1f) != 0f }
            .distinctUntilChanged()
            .collectLatest { enabled ->
                if (!enabled) return@collectLatest
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    val sensors = context.getSystemService(SensorManager::class.java) ?: return@repeatOnLifecycle
                    val accel = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@repeatOnLifecycle
                    var lastNs = 0L
                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(e: SensorEvent) {
                            val dt = if (lastNs == 0L) 0f else ((e.timestamp - lastNs) / 1e9f).coerceAtLeast(0f)
                            if (lastNs == 0L || e.timestamp > lastNs) lastNs = e.timestamp
                            val rotation = view.display?.rotation ?: Surface.ROTATION_0
                            slosh.step(e.values[0], e.values[1], e.values[2], dt, rotation)
                            if (abs(wrapAngle(slosh.angle - angle.floatValue)) > ANGLE_EPS || (slosh.angle == 0f && angle.floatValue != 0f)) angle.floatValue = slosh.angle
                            if (abs(slosh.shake - shake.floatValue) > SHAKE_EPS || (slosh.shake == 0f && shake.floatValue != 0f)) shake.floatValue = slosh.shake
                            val shown = wave.value
                            var moved = false
                            for (i in slosh.wave.indices) if (abs(slosh.wave[i] - shown[i]) > WAVE_EPS) { moved = true; break }
                            if (moved) wave.value = slosh.wave.copyOf()
                        }
                        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
                    }
                    if (!sensors.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)) return@repeatOnLifecycle
                    try {
                        awaitCancellation()
                    } finally {
                        sensors.unregisterListener(listener)
                    }
                }
            }
    }
    return state
}

internal val LocalWater = staticCompositionLocalOf { Water.STILL }
