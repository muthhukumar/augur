package com.muthukumar.augur.feature.home

import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.tint.Tint
import dev.tint.pressable
import kotlin.math.abs
import kotlin.math.roundToInt

private val RADIUS = 38.dp
/** The bubble throws light around it, so its picture is this many times its size. */
private const val AROUND = 1.9f
/** How much it keeps glowing while someone waits. */
private const val WAITS = .3f

/**
 * Home, gathered into a bubble of clear glass: the wallpaper is all there is besides. It moves only when the phone
 * is tilted. It lights up once when one more of [news] (who wrote, who to call) is there, and glows a little as long
 * as somebody is. A tap opens home.
 */
@Composable
internal fun Bubble(aside: Aside, news: Set<String>, onOpen: () -> Unit) {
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
    val tilt by rememberTilt(on = aside.isAway)
    val shader = remember { RuntimeShader(BUBBLE) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val side = RADIUS * 2 * AROUND
    Box(
        Modifier.offset { (aside.bubble - Offset(side.toPx() / 2, side.toPx() / 2)).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }.size(side)
            .graphicsLayer {
                // There as the first parts arrive, whole when all of them are in.
                val p = ((aside.progress - .25f) / .75f).coerceIn(0f, 1f)
                alpha = (p * 2f).coerceAtMost(1f)
                scaleX = .35f + .65f * p
                scaleY = scaleX
            }
            .drawBehind {
                shader.setFloatUniform("side", size.width)
                shader.setFloatUniform("tilt", tilt.x, tilt.y)
                shader.setFloatUniform("glow", glow.value)
                drawRect(brush)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(RADIUS * 2).clip(CircleShape).pressable(onClick = onOpen)
                .semantics {
                    contentDescription = if (news.isEmpty()) "Home is put away" else "Home is put away. ${news.joinToString()}"
                    onClick("Open home") { onOpen(); true }
                }
                .testTag("bubble"),
        )
    }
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

/**
 * A bubble he picked over a marble and a moon: almost nothing, a rim, a thin film of colours, a window's light on it
 * and light gathering at its bottom. Worked out per pixel, so it stays sharp and turns with the light when tilted.
 */
private const val BUBBLE = """
uniform float side;
uniform float2 tilt;
uniform float glow;

float hash(float3 p) { p = fract(p * .3183 + .1); p *= 17.; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }
float noise(float3 x) {
    float3 i = floor(x); float3 f = fract(x); f = f * f * (3. - 2. * f);
    return mix(mix(mix(hash(i), hash(i + float3(1, 0, 0)), f.x), mix(hash(i + float3(0, 1, 0)), hash(i + float3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + float3(0, 0, 1)), hash(i + float3(1, 0, 1)), f.x), mix(hash(i + float3(0, 1, 1)), hash(i + float3(1, 1, 1)), f.x), f.y), f.z);
}
float clouds(float3 p) { return .5 * noise(p) + .25 * noise(p * 2.03 + 7.1) + .125 * noise(p * 4.12 + 21.5) + .0625 * noise(p * 8.36 + 50.7); }

half4 main(float2 at) {
    float2 p = (at * 2. - side) / side * float2(1.9, -1.9);
    float d = length(p);
    float px = 3.8 / side;
    float3 tint = float3(.62, .9, .8);
    float3 L = normalize(float3(-.55 + tilt.x * .5, .75 + tilt.y * .5, .7));

    // The light it throws around it, and its shadow.
    float halo = exp(-max(d - 1., 0.) * 3.4) * (1. - smoothstep(1.15, 1.9, d));
    float2 low = (p - float2(0., -1.04)) * float2(1.1, 4.);
    float shade = exp(-dot(low, low)) * .5;
    float3 col = tint * halo * (.34 + .75 * glow);
    float al = halo * (.12 + .3 * glow) + shade * (1. - halo) * .5;

    float inside = 1. - smoothstep(1. - px, 1. + px, d);
    if (inside > 0.) {
        float z = sqrt(max(0., 1. - d * d));
        float3 n = float3(p, z);
        float rim = pow(1. - z, 3.);
        float facing = max(reflect(-L, n).z, 0.);
        float spot = pow(facing, 70.);
        float soft = pow(facing, 9.) * .3;
        float lit = glow * glow; // it fills with light when it flashes; what stays afterwards is at its rim
        float film = 6.2 * (1. - z) + clouds(float3(p * 1.4 + tilt * .3, 2.)) * 2.4;
        float3 hue = .5 + .5 * cos(film + float3(0., 1.5, 2.7));
        float3 s = mix(float3(.75, .95, .88), hue, .45) * (rim * 1.15 + .035);
        s += tint * pow(max(dot(n, normalize(float3(.45 - tilt.x * .3, -.85, .2))), 0.), 5.) * .55;
        s += tint * lit * (1. - rim) * .5;
        float o = clamp(rim * .95 + .09 + lit * .4 + soft * .6, 0., 1.);
        float window = (1. - smoothstep(0., .055, abs(d - .8))) * smoothstep(.78, .97, dot(normalize(p + .0001), normalize(float2(-.62 + tilt.x * .3, .78)))) * .85;
        s += window * float3(.95, 1., .98);
        s += soft * .1 + spot * .95 + tint * lit * .28;
        o = max(max(o, window * .85), spot);
        col = mix(col, s * o, inside);
        al = mix(al, o, inside);
    }
    col = min(col, float3(1.));
    al = clamp(max(al, max(col.r, max(col.g, col.b))), 0., 1.);
    return half4(half3(col), half(al));
}
"""
