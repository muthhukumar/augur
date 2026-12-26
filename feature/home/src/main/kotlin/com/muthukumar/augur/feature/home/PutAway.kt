package com.muthukumar.augur.feature.home

import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.muthukumar.augur.core.data.AwayForm
import dev.tint.Tint
import dev.tint.pressable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext

/** What home put away measures from its middle, whatever it is. */
internal val AWAY_RADIUS = 38.dp
/** How much it keeps glowing while someone waits. */
private const val WAITS = .3f
private const val STEP_NS = 15_000_000L
private const val DAY_S = 3600f

/** What moves the one thing on home that moves by itself: read it while drawing. */
@Stable
internal class Mood(private val glows: () -> Float, private val tilts: State<Offset>, private val seconds: State<Float>) {
    /** 1 when someone just wrote, [WAITS] as long as he waits. */
    val glow get() = glows()
    val tilt get() = tilts.value
    val time get() = seconds.value
}

/**
 * Home, put away: the wallpaper is all there is besides. It lights up once when one more of [news] (who wrote, who to
 * call) is there, and glows a little as long as somebody is. A tap opens home; [onHold] says where it was held.
 */
@Composable
internal fun PutAway(aside: Aside, news: Set<String>, onOpen: () -> Unit, onHold: (Rect) -> Unit) {
    if (aside.isWhole) return
    val motion = Tint.motion
    val glow = remember { Animatable(0f) }
    val told = remember { mutableSetOf<String>() }
    LaunchedEffect(news) {
        val more = told.addAll(news)
        told.retainAll(news)
        if (more) glow.animateTo(1f, motion.page())
        glow.animateTo(if (news.isEmpty()) 0f else WAITS, motion.page())
    }
    val tilt = rememberTilt(on = aside.isAway)
    val time = rememberDrift(on = aside.isAway)
    val mood = remember(glow, tilt, time) { Mood(glow::value, tilt, time) }
    when (aside.form) {
        AwayForm.BUBBLE -> Bubble(aside, mood)
        AwayForm.HOLE -> Hole(aside, mood)
        AwayForm.CAT -> Cat(aside, mood)
    }
    val bounds = rememberBounds()
    Box(
        Modifier.around(aside, AWAY_RADIUS * 2).then(bounds.modifier).clip(CircleShape).pressable(onLongClick = { bounds.value?.let(onHold) }, onClick = onOpen)
            .semantics {
                contentDescription = if (news.isEmpty()) "Home is put away" else "Home is put away. ${news.joinToString()}"
                onClick("Open home") { onOpen(); true }
                onLongClick("Change what it is") { bounds.value?.let(onHold); true }
            }
            .testTag("away"),
    )
}

/** A square of [side] with its middle where home went. */
internal fun Modifier.around(aside: Aside, side: Dp): Modifier =
    offset { (aside.place - Offset(side.toPx() / 2, side.toPx() / 2)).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }.requiredSize(side)

/** A picture worked out for every pixel by [code]; [set] gives it its numbers each time it is drawn. */
@Composable
internal fun Modifier.painted(code: String, set: RuntimeShader.(Size) -> Unit): Modifier {
    val shader = remember(code) { RuntimeShader(code) }
    val brush = remember(shader) { ShaderBrush(shader) }
    return drawBehind { shader.set(size); drawRect(brush) }
}

/**
 * Seconds for what moves by itself. They only pass while it is there ([on]) and home is in front, and not at all when
 * animations are turned off on the phone. Something this slow doesn't need every frame: one [every] so many nanoseconds.
 */
@Composable
internal fun rememberDrift(on: Boolean, every: Long = STEP_NS): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(on, lifecycle) {
        if (!on || currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) withInfiniteAnimationFrameNanos { now ->
                val step = now - last
                if (last == 0L) last = now
                else if (step >= every) { time.floatValue = (time.floatValue + (step / 1e9f).coerceAtMost(.1f)) % DAY_S; last = now }
            }
        }
    }
    return time
}

/** How the phone is held, about -1 to 1 each way from how one looks at it. Only watched while [on] and in front; a phone lying still changes nothing. */
@Composable
private fun rememberTilt(on: Boolean): State<Offset> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    LifecycleResumeEffect(on) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val to = Offset(-e.values[0] / SensorManager.GRAVITY_EARTH, .7f - e.values[1] / SensorManager.GRAVITY_EARTH)
                val step = (to - tilt.value) * .18f
                if (abs(step.x) + abs(step.y) > .002f) tilt.value += step
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (on) sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
    return tilt
}

/** What the shaders share: soft noise, like breath. */
internal const val NOISE = """
float hash(float3 p) { p = fract(p * .3183 + .1); p *= 17.; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }
float noise(float3 x) {
    float3 i = floor(x); float3 f = fract(x); f = f * f * (3. - 2. * f);
    return mix(mix(mix(hash(i), hash(i + float3(1, 0, 0)), f.x), mix(hash(i + float3(0, 1, 0)), hash(i + float3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + float3(0, 0, 1)), hash(i + float3(1, 0, 1)), f.x), mix(hash(i + float3(0, 1, 1)), hash(i + float3(1, 1, 1)), f.x), f.y), f.z);
}
float clouds(float3 p) { return .5 * noise(p) + .25 * noise(p * 2.03 + 7.1) + .125 * noise(p * 4.12 + 21.5) + .0625 * noise(p * 8.36 + 50.7); }
"""
