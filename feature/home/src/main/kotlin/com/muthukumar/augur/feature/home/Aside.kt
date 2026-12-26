package com.muthukumar.augur.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.design.AugurHaptics
import dev.tint.TintMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How small home gets, and how far a pinch has to go to leave it there. */
private const val SMALL = .3f
private const val ENOUGH = .3f

/**
 * Home out of the wallpaper's way: pinched together it shrinks, with the fingers, into the corner, and stays there
 * as a small version of itself until he touches it.
 */
@Stable
internal class Aside(private val scope: CoroutineScope, private val motion: TintMotion, private val haptics: AugurHaptics) {
    private val part = Animatable(0f)
    /** 0: home as it is, 1: small, at the side. */
    val progress: Float get() = part.value
    val isSmall: Boolean get() = part.targetValue == 1f && !following
    private var following by mutableStateOf(false)

    fun follow(to: Float) {
        following = true
        val was = part.value > ENOUGH
        if (to > ENOUGH != was) haptics.threshold(to > ENOUGH)
        scope.launch { part.snapTo(to.coerceIn(0f, 1f)) }
    }

    fun letGo() { following = false; settle(part.value > ENOUGH) }
    fun settle(small: Boolean) { scope.launch { part.animateTo(if (small) 1f else 0f, motion.page()) } }
    /** Back at once: he comes home to home as he knows it. */
    fun reset() { following = false; scope.launch { part.snapTo(0f) } }

    fun GraphicsLayerScope.shrink() {
        val p = part.value
        if (p == 0f) return
        transformOrigin = TransformOrigin(1f, 1f)
        val s = 1f - (1f - SMALL) * p
        scaleX = s; scaleY = s
        translationX = -14.dp.toPx() * p
        translationY = -30.dp.toPx() * p
    }
}

@Composable
internal fun rememberAside(motion: TintMotion, haptics: AugurHaptics): Aside {
    val scope = rememberCoroutineScope()
    return remember(haptics) { Aside(scope, motion, haptics) }
}

/** Two fingers moving together shrink home. What is under them doesn't feel the touch any more. */
@Composable
internal fun Modifier.pinchedAside(aside: Aside, onStart: () -> Unit): Modifier {
    val start by rememberUpdatedState(onStart)
    return pointerInput(aside) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var apart = 0f // how far the fingers were from their middle when the second one came down
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.none { it.pressed }) break
                if (event.changes.count { it.pressed } < 2) { if (apart > 0f) event.changes.forEach { it.consume() }; continue }
                val size = event.calculateCentroidSize()
                if (apart == 0f) { apart = size; start() }
                event.changes.forEach { it.consume() }
                // Fingers half as far apart: home is small.
                if (size < apart || aside.progress > 0f) aside.follow((1f - size / apart) * 2f)
            }
            if (apart > 0f) aside.letGo()
        }
    }
}
