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
 * How tilt and shaking move water inside a jar, driven by the accelerometer (m/s² in sensor coordinates).
 * Gravity keeps the resting surface level in the world; sudden movement kicks an underdamped swing and lifts
 * the ripples, then both settle back to level.
 */
internal class Slosh {
    private var gravX = 0f
    private var gravY = GRAVITY
    private var gravZ = 0f
    private var lastRotation = Surface.ROTATION_0
    private var seeded = false
    private var target = 0f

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

    /** Drops velocity, shake, and the cached gravity baseline (for example while paused). */
    fun pause() {
        seeded = false
        lastRotation = Surface.ROTATION_0
        target = 0f
        angle = 0f
        velocity = 0f
        shake = 0f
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
            gravX = fx
            gravY = fy
            gravZ = fz
            lastRotation = rot
            seeded = true
            target = tiltTarget(gravX, gravY, 0f)
            angle = target
            velocity = 0f
            shake = 0f
            return
        }
        if (rot != lastRotation) {
            val delta = (rot - lastRotation) and 3
            repeat(delta) {
                val oldX = gravX
                gravX = gravY
                gravY = -oldX
                target = wrapAngle(target + HALF_PI)
                angle = wrapAngle(angle + HALF_PI)
            }
            lastRotation = rot
        }
        if (dt <= 0f) return
        val clamped = dt.coerceAtMost(MAX_DT)

        // Separate slow gravity (tilt) from quick acceleration (shake). While shaking strongly, slow the gravity
        // filter so rapid back-and-forth motion doesn't masquerade as a tilted phone.
        val mag = sqrt(fx * fx + fy * fy + fz * fz)
        val tau = if (abs(mag - GRAVITY) > SHAKE_G_GAP) TAU_SHAKE else TAU_TILT
        val alpha = clamped / (tau + clamped)
        gravX += (fx - gravX) * alpha
        gravY += (fy - gravY) * alpha
        gravZ += (fz - gravZ) * alpha

        val linX = fx - gravX
        val linY = fy - gravY
        val linZ = fz - gravZ
        val desired = tiltTarget(gravX, gravY, target)
        val follow = clamped / (TAU_TILT + clamped)
        target = wrapAngle(target + wrapAngle(desired - target) * follow)
        if (desired == 0f && abs(target) < SNAP_ANGLE) target = 0f

        val steps = if (clamped > SUB_DT) 2 else 1
        val h = clamped / steps
        val excess = (sqrt(linX * linX + linY * linY + linZ * linZ) - SHAKE_DEAD).coerceAtLeast(0f)
        repeat(steps) {
            val err = wrapAngle(target - angle)
            // Lateral shake along the surface pushes the water toward the trailing wall.
            val tang = linX * cos(angle) - linY * sin(angle)
            val accel = OMEGA * OMEGA * err - 2f * ZETA * OMEGA * velocity + tang * KICK
            velocity = (velocity + accel * h).coerceIn(-MAX_VEL, MAX_VEL)
            angle = wrapAngle(angle + velocity * h)
        }
        shake = (shake * exp(-clamped / SHAKE_CALM) + excess * SHAKE_GAIN * clamped).coerceIn(0f, MAX_SHAKE)
        if (abs(wrapAngle(target - angle)) < SNAP_ANGLE && abs(velocity) < SNAP_VEL && shake < SNAP_SHAKE) {
            angle = target
            velocity = 0f
            shake = 0f
        }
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
        private const val MAX_DT = .05f
        private const val SUB_DT = .025f
        private const val TAU_TILT = .14f
        private const val TAU_SHAKE = .6f
        private const val SHAKE_G_GAP = 2.5f
        private const val FLAT_MIN = 1.2f
        private const val FLAT_FULL = 2.5f
        private const val MIN_BLEND_MAG = .5f
        private const val OMEGA = 8.5f
        private const val ZETA = .3f
        private const val KICK = 2.4f
        private const val MAX_VEL = 10f
        private const val SHAKE_DEAD = 1.2f
        private const val SHAKE_GAIN = .9f
        private const val SHAKE_CALM = 1.1f
        const val MAX_SHAKE = 1.5f
        private const val SNAP_ANGLE = .002f
        private const val SNAP_VEL = .01f
        private const val SNAP_SHAKE = .008f
    }
}

private fun normalizeRotation(rotation: Int): Int = when (rotation) {
    Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270 -> rotation
    else -> Surface.ROTATION_0
}

/** Wraps [angle] in radians into (-PI, PI]. */
internal fun wrapAngle(angle: Float): Float {
    val turn = (2.0 * PI).toFloat()
    var a = angle % turn
    if (a > PI.toFloat()) a -= turn
    if (a <= -PI.toFloat()) a += turn
    return a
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
            val wave = .62f * sin(TURN * 1.05f * s - way * 1.6f * t + own + lag) + .38f * sin(TURN * 1.7f * s + way * 1.05f * t + 2 * own + lag)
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
            val v = level + h * (.62f * sin(k - way * 1.3f * t + .6f + lag) + .38f * sin(1.7f * k + way * .9f * t + 1.2f + 2 * lag))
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
        val STILL = Water(mutableFloatStateOf(0f))
    }
}

private class SloshState(val angle: State<Float>, val shake: State<Float>)

/** Home's water: it moves while there is some ([on]) and home is in front, responds to tilt and shaking, and sways with every [visit]. */
@Composable
internal fun rememberWater(on: Boolean, visit: Int): Water {
    // At this pace a wave moves less than a third of a pixel at a time.
    val time = rememberDrift(on, every = 30_000_000L)
    val motion = rememberSlosh(on)
    val water = remember(time, motion) { Water(time, motion.angle, motion.shake) }
    // With animations off it would stay as it is while it sways.
    LaunchedEffect(visit, on) { if (on && currentCoroutineContext()[MotionDurationScale]?.scaleFactor != 0f) water.picksUp() }
    return water
}

private const val ANGLE_EPS = .001f
private const val SHAKE_EPS = .004f

/** Watches the accelerometer while [on], home is resumed, and animations are enabled. */
@Composable
private fun rememberSlosh(on: Boolean): SloshState {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val angle = remember { mutableFloatStateOf(0f) }
    val shake = remember { mutableFloatStateOf(0f) }
    val state = remember(angle, shake) { SloshState(angle, shake) }
    LaunchedEffect(on, lifecycle, view) {
        if (!on) {
            angle.floatValue = 0f
            shake.floatValue = 0f
            return@LaunchedEffect
        }
        val motionScale = currentCoroutineContext()[MotionDurationScale]
        snapshotFlow { (motionScale?.scaleFactor ?: 1f) != 0f }
            .distinctUntilChanged()
            .collectLatest { enabled ->
                if (!enabled) {
                    angle.floatValue = 0f
                    shake.floatValue = 0f
                    return@collectLatest
                }
                val slosh = Slosh()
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
                        }
                        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
                    }
                    if (!sensors.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)) return@repeatOnLifecycle
                    try {
                        awaitCancellation()
                    } finally {
                        sensors.unregisterListener(listener)
                        slosh.pause()
                        angle.floatValue = 0f
                        shake.floatValue = 0f
                    }
                }
            }
    }
    return state
}

internal val LocalWater = staticCompositionLocalOf { Water.STILL }
