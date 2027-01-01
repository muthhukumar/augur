package com.muthukumar.augur.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.muthukumar.augur.core.data.AwayForm
import com.muthukumar.augur.core.design.AugurHaptics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far the fingers lead. From there home goes by itself, however quick they were. */
private const val ENOUGH = .3f
/** Fingers that met would have moved home this far in, if it only followed them. */
private const val LEADS = 2f
/** Coming out takes this much of the time going in takes. */
private const val OUT = .72f

/** How long all of home takes to go into it, in milliseconds. */
private val AwayForm.wayIn: Int get() = when (this) { AwayForm.BUBBLE -> 1100; AwayForm.HOLE -> 1250; AwayForm.CAT -> 1300 }
/** The part farthest from it starts this much later than the nearest. */
private val AwayForm.spread: Float get() = if (this == AwayForm.CAT) .5f else .45f

/**
 * Home out of the wallpaper's way: a pinch starts it, and every part of it goes into the [form] in the corner, the nearest
 * first. Only a tap on that opens it again: not a restart, not a touch anywhere else.
 */
@Stable
internal class Aside(private val scope: CoroutineScope, private val haptics: AugurHaptics, private val onChange: (away: Boolean) -> Unit) {
    /** What it goes into, and so how. */
    var form by mutableStateOf(AwayForm.BUBBLE)
    private val part = Animatable(0f)
    /** 0: home as it is, 1: all of it is in. */
    val progress: Float get() = part.value
    var isAway by mutableStateOf(false)
        private set
    /** Nothing of home is left outside, so nothing of it can be touched or read out. Not before the fingers are up: what was under them still has to feel that. */
    val isGone: Boolean by derivedStateOf { isAway && part.value == 1f && !isPinched }
    private var isPinched by mutableStateOf(false)
    /** Nothing is put away. */
    val isWhole: Boolean by derivedStateOf { part.value == 0f }
    /** Where it all goes, on the screen. */
    var place by mutableStateOf(Offset.Zero)

    /** How he left it, at once. */
    fun restore(away: Boolean) {
        if (away == isAway) return
        isAway = away
        scope.launch { part.snapTo(if (away) 1f else 0f) }
    }

    /** All of it away at once: nobody is looking. */
    fun rest() {
        if (!isAway) { isAway = true; onChange(true) }
        scope.launch { part.snapTo(1f) }
    }

    fun follow(to: Float) {
        isPinched = true
        if (isAway) return
        if (to > ENOUGH) { haptics.threshold(true); settle(away = true) }
        else scope.launch { part.snapTo(to.coerceAtLeast(0f)) }
    }

    fun letGo() {
        isPinched = false
        if (!isAway) settle(away = false)
    }

    /** Goes the rest of the way in its own time. */
    fun settle(away: Boolean) {
        if (away != isAway) { isAway = away; onChange(away) }
        val to = if (away) 1f else 0f
        scope.launch { part.animateTo(to, tween((form.wayIn * abs(to - part.value) * if (away) 1f else OUT).roundToInt(), easing = LinearEasing)) }
    }

    /** How much is going in or coming out just now, 0 to 1. */
    fun rush(): Float = part.value.let { if (it <= .25f || it == 1f) 0f else sin(PI.toFloat() * (it - .25f) / .75f) }
}

/** [away] is how he left it. */
@Composable
internal fun rememberAside(haptics: AugurHaptics, form: AwayForm, away: Boolean, onChange: (away: Boolean) -> Unit): Aside {
    val scope = rememberCoroutineScope()
    val change by rememberUpdatedState(onChange)
    val aside = remember(haptics) { Aside(scope, haptics) { change(it) } }
    aside.form = form
    LaunchedEffect(aside, away) { aside.restore(away) }
    return aside
}

/** Where home's parts go. Without one, they stay where they are. */
internal val LocalAside = staticCompositionLocalOf<Aside?> { null }

/** One part of home on its way in. Put it outside anything else that moves the part. */
@Composable
internal fun Modifier.gathered(): Modifier {
    val aside = LocalAside.current ?: return this
    val from = remember { arrayOf(Offset.Unspecified) }
    return onGloballyPositioned { from[0] = it.positionInRoot() + it.size.toSize().center }.graphicsLayer {
        val p = aside.progress
        if (p == 0f) return@graphicsLayer
        if (from[0] == Offset.Unspecified) { alpha = 0f; return@graphicsLayer }
        val way = aside.place - from[0]
        val far = (way.getDistance() / aside.place.getDistance().coerceAtLeast(1f)).coerceIn(0f, 1f)
        val spread = aside.form.spread
        val here = ((p - spread * far) / (1f - spread)).coerceIn(0f, 1f)
        if (here > 0f) when (aside.form) {
            AwayForm.BUBBLE -> drawnIn(way, here)
            AwayForm.HOLE -> sucked(way, here, far)
            AwayForm.CAT -> jumps(way, here, far)
        }
    }
}

/** Into the bubble: slow at first, then drawn in. */
private fun GraphicsLayerScope.drawnIn(way: Offset, h: Float) {
    val gone = h * h
    translationX = way.x * gone
    translationY = way.y * gone
    scaleX = 1f - .92f * gone
    scaleY = scaleX
    alpha = 1f - smooth(.75f, 1f, h)
}

/** Into the black hole: around it, faster and faster, and pulled long towards it. */
private fun GraphicsLayerScope.sucked(way: Offset, h: Float, far: Float) {
    val left = 1f - h.pow(2.3f)
    val turn = 2.5f * (1f - left).pow(3) * (.8f + .25f * far) // near the hole most of all, so nothing swings off the screen on the way
    val x = (-way.x * cos(turn) + way.y * sin(turn)) * left
    val y = (-way.x * sin(turn) - way.y * cos(turn)) * left
    translationX = way.x + x
    translationY = way.y + y
    val along = (Math.toDegrees(atan2(y, x).toDouble()).toFloat() + 180f).mod(180f) - 90f // its long side points at the hole
    rotationZ = along * smooth(.15f, .7f, h)
    scaleX = lerp(1f, .05f, h.pow(1.5f))
    scaleY = lerp(1f, .34f, h.pow(1.8f)) * (1f + .75f * smooth(.35f, .95f, h) * (1f - h))
    alpha = 1f - smooth(.9f, 1f, h)
}

/** Into the cat's water: a jump, and in with a splash. */
private fun GraphicsLayerScope.jumps(way: Offset, h: Float, far: Float) {
    val u = h.pow(1.25f)
    val dive = smooth(.86f, 1f, h)
    val high = (70f + 60f * far) * 4f * u * (1f - u) * (1f - .3f * far)
    translationX = way.x * u
    translationY = (way.y + 24.dp.toPx()) * u - high.dp.toPx() + 10.dp.toPx() * dive
    rotationZ = 26f * sin(u * PI.toFloat()) * sign(way.x)
    val size = lerp(1f, .3f, smooth(0f, .85f, h))
    scaleX = size * (1f + .4f * dive)
    scaleY = size * (1f - .8f * dive)
    alpha = 1f - dive
}

/** 0 before [from], 1 after [to], and gently from one to the other. */
internal fun smooth(from: Float, to: Float, x: Float): Float = ((x - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/** What doesn't travel, like the glass itself: it clears before the last parts are in. */
@Composable
internal fun Modifier.clears(): Modifier {
    val aside = LocalAside.current ?: return this
    return graphicsLayer { alpha = (1f - aside.progress * 1.9f).coerceIn(0f, 1f) }
}

/** How far the fingers are from their middle. Compose's own measure leaves out a finger that only just came down. */
private fun apart(down: List<PointerInputChange>): Float {
    val middle = down.fold(Offset.Zero) { sum, it -> sum + it.position } / down.size.toFloat()
    return down.fold(0f) { sum, it -> sum + (it.position - middle).getDistance() } / down.size
}

/** Two fingers moving together put home away. What is under them doesn't feel the touch any more. */
@Composable
internal fun Modifier.pinchedAside(aside: Aside, onStart: () -> Unit): Modifier {
    val start by rememberUpdatedState(onStart)
    return pointerInput(aside) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (aside.isAway) return@awaitEachGesture
            var fingers = 0
            var apart = 0f // how far they are apart when home is whole
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val down = event.changes.filter { it.pressed }
                    if (down.isEmpty()) break
                    if (fingers > 0) event.changes.forEach { it.consume() }
                    if (down.size < 2) continue
                    val size = apart(down).coerceAtLeast(1f)
                    if (down.size != fingers) {
                        if (fingers == 0) { start(); event.changes.forEach { it.consume() } }
                        // One finger more or less moves their middle, not home.
                        fingers = down.size
                        apart = size / (1f - aside.progress / LEADS)
                    }
                    aside.follow((1f - size / apart) * LEADS)
                }
            } finally {
                if (fingers > 0) aside.letGo()
            }
        }
    }
}
