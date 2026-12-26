package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Home, sucked into a black hole: nothing but black, a line of light, a broad ring lying around it, and dust that is drawn in. */
@Composable
internal fun Hole(aside: Aside, mood: Mood) = Box(
    Modifier.around(aside, AWAY_RADIUS * REACH * 2).painted(HOLE) { size ->
        setFloatUniform("side", size.width)
        setFloatUniform("tilt", mood.tilt.x, mood.tilt.y)
        setFloatUniform("glow", mood.glow)
        setFloatUniform("time", mood.time)
        // It opens before the first part of home gets there, and swells while it takes them in.
        setFloatUniform("form", smooth(0f, .3f, aside.progress) * (1f + .16f * aside.rush()))
        setFloatUniform("feed", aside.rush())
    },
)

/** How far its picture reaches from the middle, in [AWAY_RADIUS]. */
private const val REACH = 3.79f

/** Lengths are in [AWAY_RADIUS]. */
private const val HOLE = """
uniform float side;
uniform float2 tilt;
uniform float glow;
uniform float time;
uniform float form;
uniform float feed;
""" + NOISE + """
float4 over(float4 c, float3 s, float o) { return float4(s * o + c.rgb * (1. - o), o + c.a * (1. - o)); }

half4 main(float2 at) {
    float2 p = (at * 2. - side) / side * float2(3.79, -3.79);
    float faded = 1. - smoothstep(2.7, 3.4, length(p));
    if (form < .02 || faded <= 0.) return half4(0.);
    p /= form;
    float d = length(p);
    float px = 7.6 / side / form;
    float an = atan(p.y, p.x);
    float rs = .7;
    float lit = .5 + .5 * sin(an + .9 + tilt.x);
    float cor = exp(-max(d - rs, 0.) * 5.) * (.24 + .5 * lit + .7 * glow + .5 * feed);
    float3 light = mix(float3(.62, .9, .78), float3(1., .93, .74), lit);
    float4 c = float4(light * cor * .75, max(cor * .7, exp(-max(d - rs, 0.) * 2.4) * .4));

    // Dust on its way in, faster the nearer it is.
    if (d > rs * .95) for (int i = 0; i < 16; i++) {
        float n = float(i);
        float h1 = fract(sin(n * 12.989 + 4.1) * 437.58);
        float h2 = fract(sin(n * 78.233 + 1.7) * 931.27);
        float l = fract(time * (.1 + .07 * h1) + h2);
        float rr = mix(2.1, rs * .97, pow(l, 1.7));
        float b = n * 2.4 + 5.2 * pow(l, 2.2);
        float da = mod(b - an + 3.14159, 6.28318) - 3.14159;
        float tail = .1 + .55 * l;
        float t = clamp(da / tail, 0., 1.);
        float off = (d - rr - t * .16 * (1. - l)) / (.012 + .02 * h1);
        float line = exp(-off * off) * step(0., da) * step(da, tail) * (1. - t) * smoothstep(0., .2, l);
        c.rgb += light * line * .9;
        c.a = max(c.a, line);
    }

    // The ring lies nearly flat: its far half goes behind the hole, its near half in front.
    float ro = -.13 + tilt.x * .08;
    float k = .2 + tilt.y * .05;
    float2 q = float2(cos(ro) * p.x + sin(ro) * p.y, -sin(ro) * p.x + cos(ro) * p.y);
    float2 e = float2(q.x, q.y / k);
    float r = length(e);
    float x = (r - 1.02) / .56;
    float o = 0.;
    float3 band = float3(0.);
    if (x > 0. && x < 1.) {
        float a = atan(e.y, e.x);
        float near = .5 + .5 * cos(a + .35);
        float groove = .55 + .45 * noise(float3(r * 21., 3., 0.));
        float drift = .72 + .5 * clouds(float3(cos(a + time * .5) * 2.2, sin(a + time * .5) * 2.2, r * 5.));
        float gap = (x - .62) / .045;
        o = smoothstep(0., .09, x) * (1. - smoothstep(.8, 1., x)) * groove * drift * (.42 + .6 * near + .4 * glow) * (1. - .85 * exp(-gap * gap));
        o = clamp(o * (1. + .4 * feed), 0., 1.);
        band = mix(float3(.5, .8, .68), float3(1., .92, .72), near);
    }
    if (q.y > 0.) c = over(c, band, o * .8);
    c = over(c, float3(0.), 1. - smoothstep(rs - px, rs + px, d));
    float edge = (d - rs) / mix(.011, .034, lit);
    float line = exp(-edge * edge);
    c.rgb += light * line * (.35 + .8 * lit + .4 * glow);
    c.a = max(c.a, line);
    if (q.y <= 0.) c = over(c, band, o);

    c.rgb = min(c.rgb, float3(1.));
    c.a = clamp(max(c.a, max(c.r, max(c.g, c.b))), 0., 1.);
    return half4(c * faded);
}
"""
