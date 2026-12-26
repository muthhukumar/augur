package com.muthukumar.augur.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import com.muthukumar.augur.core.design.AugurHaptics
import dev.tint.TintMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far a pinch has to go for home to stay away. */
private const val ENOUGH = .3f
/** The part farthest from the bubble starts this much later than the nearest. */
private const val SPREAD = .45f

/**
 * Home out of the wallpaper's way: pinched together, every part of it goes into a bubble in the corner, with the
 * fingers, the nearest first. Only a tap on the bubble opens it again: not coming home, not a restart, not a touch
 * anywhere else.
 */
@Stable
internal class Aside(private val scope: CoroutineScope, private val motion: TintMotion, private val haptics: AugurHaptics, private val onChange: (away: Boolean) -> Unit) {
    private val part = Animatable(0f)
    /** 0: home as it is, 1: all of it in the bubble. */
    val progress: Float get() = part.value
    var isAway by mutableStateOf(false)
        private set
    /** Nothing of home is left outside, so nothing of it can be touched or read out. Not before the fingers are up: what was under them still has to feel that. */
    val isGone: Boolean by derivedStateOf { isAway && part.value == 1f }
    /** Nothing is in the bubble. */
    val isWhole: Boolean by derivedStateOf { part.value == 0f }
    /** The middle of the bubble, on the screen. */
    var bubble by mutableStateOf(Offset.Zero)

    /** How he left it, at once. */
    fun restore(away: Boolean) {
        if (away == isAway) return
        isAway = away
        scope.launch { part.snapTo(if (away) 1f else 0f) }
    }

    fun follow(to: Float) {
        val was = part.value > ENOUGH
        if (to > ENOUGH != was) haptics.threshold(to > ENOUGH)
        scope.launch { part.snapTo(to.coerceIn(0f, 1f)) }
    }

    fun letGo() = settle(part.value > ENOUGH)

    fun settle(away: Boolean) {
        if (away != isAway) { isAway = away; onChange(away) }
        scope.launch { part.animateTo(if (away) 1f else 0f, motion.page()) }
    }
}

/** [away] is how he left it. */
@Composable
internal fun rememberAside(motion: TintMotion, haptics: AugurHaptics, away: Boolean, onChange: (away: Boolean) -> Unit): Aside {
    val scope = rememberCoroutineScope()
    val change by rememberUpdatedState(onChange)
    val aside = remember(haptics) { Aside(scope, motion, haptics) { change(it) } }
    LaunchedEffect(aside, away) { aside.restore(away) }
    return aside
}

/** The bubble home's parts go into. Without one, they stay where they are. */
internal val LocalAside = staticCompositionLocalOf<Aside?> { null }

/** One part of home on its way into the bubble. Put it outside anything else that moves the part. */
@Composable
internal fun Modifier.gathered(): Modifier {
    val aside = LocalAside.current ?: return this
    val from = remember { arrayOf(Offset.Unspecified) }
    return onGloballyPositioned { from[0] = it.positionInRoot() + it.size.toSize().center }.graphicsLayer {
        val p = aside.progress
        if (p == 0f) return@graphicsLayer
        if (from[0] == Offset.Unspecified) { alpha = 0f; return@graphicsLayer }
        val way = aside.bubble - from[0]
        val late = SPREAD * (way.getDistance() / aside.bubble.getDistance().coerceAtLeast(1f)).coerceIn(0f, 1f)
        val here = ((p - late) / (1f - SPREAD)).coerceIn(0f, 1f)
        val gone = here * here // slow at first, then drawn in
        translationX = way.x * gone
        translationY = way.y * gone
        scaleX = 1f - .92f * gone
        scaleY = scaleX
        alpha = 1f - ((here - .75f) / .25f).coerceIn(0f, 1f)
    }
}

/** What doesn't travel, like the glass itself: it clears before the last parts are in. */
@Composable
internal fun Modifier.clears(): Modifier {
    val aside = LocalAside.current ?: return this
    return graphicsLayer { alpha = (1f - aside.progress * 1.5f).coerceIn(0f, 1f) }
}

/** Two fingers moving together put home away. What is under them doesn't feel the touch any more. */
@Composable
internal fun Modifier.pinchedAside(aside: Aside, onStart: () -> Unit): Modifier {
    val start by rememberUpdatedState(onStart)
    return pointerInput(aside) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (aside.isAway) return@awaitEachGesture
            var apart = 0f // how far the fingers were from their middle when the second one came down
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.none { it.pressed }) break
                if (event.changes.count { it.pressed } < 2) { if (apart > 0f) event.changes.forEach { it.consume() }; continue }
                val size = event.calculateCentroidSize()
                if (apart == 0f) { apart = size; start() }
                event.changes.forEach { it.consume() }
                // Fingers half as far apart: everything is in.
                if (size < apart || aside.progress > 0f) aside.follow((1f - size / apart) * 2f)
            }
            if (apart > 0f) aside.letGo()
        }
    }
}
