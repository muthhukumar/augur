package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.sin

/** The black cat of his wallpaper, up to its shoulders in the water home dived into. Its eyes light up when someone writes. */
@Composable
internal fun Cat(aside: Aside, mood: Mood) = Box(
    Modifier.around(aside, AWAY_RADIUS * REACH * 2).painted(WATER) { size ->
        setFloatUniform("side", size.width)
        setFloatUniform("glow", mood.glow)
        setFloatUniform("time", mood.time)
        setFloatUniform("form", smooth(.02f, .4f, aside.progress))
        setFloatUniform("feed", aside.rush())
    }.drawBehind { cat(mood.time, mood.glow, mood.tilt.x, up = smooth(.5f, 1f, aside.progress)) },
)

/** How far the picture reaches from the middle, in [AWAY_RADIUS]. */
private const val REACH = 3.79f

private val INK = Color(0xFF050807)
private val INNER_EAR = Color(0xFF241A20)
private val EYE = Color(0xFFE6E59C)
private val LIT = Color(0xFFE6EB96)
private val SLIT = Color(0xFF0C120C)
private val NOSE = Color(0xFF8D5F62)
private val SHINE = Color(0xFFF0CDC8).copy(alpha = .45f)
private val MOUTH = Color(0xFFC4CEB8).copy(alpha = .62f)
private val WHISKER = Color(0xFFE8ECD6).copy(alpha = .72f)

/** Traced from the wallpaper, where the middle of the cat is at 350, 745; in dp from there. */
private const val TRACED = .089f
private fun x(px: Float) = (px - 350f) * TRACED
private fun y(px: Float) = (px - 745f) * TRACED

/** A smooth closed line through [points], traced as x, y, x, y… */
private fun shape(vararg points: Int): Path = Path().apply {
    val n = points.size / 2
    fun at(i: Int) = i.mod(n).let { Offset(x(points[it * 2].toFloat()), y(points[it * 2 + 1].toFloat())) }
    moveTo(at(0).x, at(0).y)
    for (i in 0 until n) {
        val from = at(i) + (at(i + 1) - at(i - 1)) * .16f
        val to = at(i + 1) - (at(i + 2) - at(i)) * .16f
        cubicTo(from.x, from.y, to.x, to.y, at(i + 1).x, at(i + 1).y)
    }
    close()
}

private class Eye(val shape: Path, x: Int, y: Int) { val middle = Offset(x(x.toFloat()), y(y.toFloat())) }

private object Traced {
    val head = shape(183, 560, 166, 503, 132, 452, 110, 420, 105, 380, 113, 325, 125, 285, 122, 235, 230, 150, 278, 180, 345, 177, 435, 188, 500, 150, 590, 235, 586, 290, 584, 325, 593, 370, 585, 420, 562, 450, 540, 492, 523, 540, 500, 588, 430, 622, 350, 632, 270, 625, 205, 598)
    val body = shape(523, 540, 517, 600, 532, 645, 566, 700, 612, 742, 660, 772, 690, 860, 640, 960, 350, 990, 90, 960, 62, 860, 80, 752, 150, 684, 178, 622, 183, 560)
    val leftEar = shape(118, 300, 112, 170, 121, 100, 140, 61, 165, 67, 204, 98, 243, 143, 282, 186, 200, 300)
    val leftInner = shape(136, 200, 140, 120, 150, 92, 172, 104, 205, 140, 215, 175, 180, 205)
    val rightEar = shape(430, 192, 480, 156, 530, 116, 574, 95, 598, 106, 606, 152, 598, 212, 588, 300, 500, 300)
    val rightInner = shape(505, 200, 520, 160, 555, 125, 580, 118, 587, 160, 575, 225, 540, 232)
    val eyes = listOf(Eye(shape(194, 431, 222, 430, 250, 434, 270, 456, 274, 482, 247, 488, 215, 467), 244, 459), Eye(shape(504, 443, 480, 442, 450, 445, 428, 466, 419, 489, 452, 496, 488, 476), 456, 469))
    val nose = Path().apply {
        moveTo(x(321f), y(530f))
        quadraticTo(x(350f), y(522f), x(379f), y(530f)); quadraticTo(x(374f), y(552f), x(350f), y(562f)); quadraticTo(x(326f), y(552f), x(321f), y(530f))
        close()
    }
    val shine = Path().apply { moveTo(x(330f), y(532f)); quadraticTo(x(350f), y(527f), x(370f), y(532f)) }
    val mouth = Path().apply {
        moveTo(x(350f), y(562f)); lineTo(x(350f), y(577f))
        moveTo(x(293f), y(578f)); quadraticTo(x(300f), y(602f), x(326f), y(600f)); quadraticTo(x(346f), y(598f), x(350f), y(577f))
        quadraticTo(x(354f), y(598f), x(374f), y(600f)); quadraticTo(x(400f), y(602f), x(407f), y(578f))
    }
    /** Where each starts and ends at the cheek, how far out, and its bend. */
    val whiskers = listOf(floatArrayOf(540f, 262f, 498f, -16f), floatArrayOf(556f, 278f, 556f, -10f), floatArrayOf(572f, 252f, 612f, 0f))
}

/** Where the water is under the middle, in dp. */
private const val WATER_AT = 24f

/** [up] is how far it has come out of the water; [look] is where it looks, -1 to 1. */
private fun DrawScope.cat(time: Float, glow: Float, look: Float, up: Float) = withTransform({ translate(size.width / 2, size.height / 2); scale(this@cat.density, this@cat.density, Offset.Zero) }) {
    val bob = sin(time * 1.3f) * .9f
    val deep = (1f - up) * 70f + bob
    val surface = -deep // seen from the cat
    translate(0f, WATER_AT + deep) {
        // Above the water as it is, below it less and less.
        drawPath(Traced.body, Brush.verticalGradient(0f to INK, .3f to INK.copy(alpha = .72f), 1f to INK.copy(alpha = 0f), startY = surface - 5f, endY = surface + 17f))
        clipRect(-72f, -100f, 72f, surface - 4f) { head(time, glow, look) }
    }
}

private fun DrawScope.head(time: Float, glow: Float, look: Float) {
    // An ear and the eyes move now and then.
    val blink = time % 5.3f
    val open = (1f - smooth(4.9f, 5f, blink) * (1f - smooth(5.06f, 5.2f, blink))) * (1f + .14f * glow)
    val twitch = (time + 2.2f) % 7.7f
    val flick = if (twitch < .5f) sin(twitch / .5f * PI.toFloat() * 3f) * (1f - twitch / .5f) else 0f
    rotate(-9f * flick, Offset(x(190f), y(260f))) { drawPath(Traced.leftEar, INK); drawPath(Traced.leftInner, INNER_EAR) }
    rotate(6f * flick, Offset(x(520f), y(270f))) { drawPath(Traced.rightEar, INK); drawPath(Traced.rightInner, INNER_EAR) }
    drawPath(Traced.head, INK)

    if (open > .08f) for (eye in Traced.eyes) {
        val at = eye.middle
        if (glow > .02f) drawCircle(Brush.radialGradient(listOf(LIT.copy(alpha = .5f * glow), LIT.copy(alpha = 0f)), at, 13f), 13f, at)
        scale(1f, open, at + Offset(0f, .3f)) {
            drawPath(eye.shape, EYE)
            clipPath(eye.shape) {
                val wide = lerp(.62f, 1.5f, glow)
                drawOval(SLIT, at + Offset(look * 1.3f - wide, -2.5f), Size(wide * 2, 5f))
            }
        }
    }

    drawPath(Traced.nose, NOSE)
    drawPath(Traced.shine, SHINE, style = line(.5f))
    drawPath(Traced.mouth, MOUTH, style = line(.75f))
    // The whiskers lift a little with the ear and when someone writes.
    val lift = 7f * flick + 12f * glow
    val whisker = Path()
    for (side in intArrayOf(-1, 1)) for ((from, out, to, bend) in Traced.whiskers) {
        whisker.moveTo(x(350f + side * 84f), y(from))
        whisker.quadraticTo(x(350f + side * 170f), y((from + to) / 2 + bend - lift * .5f), x(350f + side * out), y(to - lift))
    }
    drawPath(whisker, WHISKER, style = line(.55f))
}

private fun line(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** The water of his wallpaper around the cat: flat patches of green with thin, broken lines of light on them. Lengths are in [AWAY_RADIUS]. */
private const val WATER = """
uniform float side;
uniform float glow;
uniform float time;
uniform float form;
uniform float feed;
""" + NOISE + """
float3 water(float3 q, float light) {
    float bend = noise(q * .9 + 11.) * 1.6;
    float v = clouds(q * 1.25 + float3(bend, -bend, 0.)) + light;
    float w = .018;
    float3 s = mix(float3(.012, .13, .115), float3(.035, .27, .225), smoothstep(.32 - w, .32 + w, v));
    s = mix(s, float3(.13, .43, .335), smoothstep(.42 - w, .42 + w, v));
    s = mix(s, float3(.27, .56, .43), smoothstep(.53 - w, .53 + w, v));
    s = mix(s, float3(.4, .65, .49), smoothstep(.66 - w, .66 + w, v));
    float shine = 1. - smoothstep(.0, .05, abs(noise(q * float3(2.1, 2.9, 1.) + bend) - .5));
    shine *= smoothstep(.5, .72, noise(q * 1.7 + 31.));
    return mix(s, float3(.72, .78, .52), shine * .72);
}

half4 main(float2 at) {
    if (form < .02) return half4(0.);
    float2 p = (at * 2. - side) / side * float2(3.79, -3.79) / form;
    float2 q = (p - float2(0., -.06)) / float2(1.66, 1.42);
    float r = length(q);
    if (r > 1.2) return half4(0.);
    float2 on = float2(p.x, (p.y + .62) * 1.7); // around the cat
    float rr = length(on);
    float wave = sin(rr * 8.5 - time * 1.7 - feed * 9.);
    float away = exp(-abs(rr - 1.) * 1.1);
    float3 s = water(float3(on * 1.15 + wave * .05, time * .07), .24 - .3 * r + .05 * wave * away);
    float ripple = smoothstep(.86, .99, wave) * away * smoothstep(.42, .62, noise(float3(on * 1.6, time * .3)));
    s = mix(s, float3(.72, .8, .55), ripple * (.5 + .4 * feed)) * (1.08 + .3 * glow - .3 * r);
    float o = (1. - smoothstep(.6, 1., r + .3 * (noise(float3(q * 2.2, 5. + time * .1)) - .5))) * .97;
    return half4(half3(min(s, float3(1.)) * o), half(o));
}
"""
