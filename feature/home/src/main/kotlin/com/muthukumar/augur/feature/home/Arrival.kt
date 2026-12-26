package com.muthukumar.augur.feature.home

import android.os.SystemClock
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * When he last came home. What changed while he was away is simply there then: for a moment, while the screen still
 * comes up, nothing slides, grows or fades in. After that a change shows as a change.
 */
internal class Arrival {
    private var at: Long? = null
    fun mark() { at = SystemClock.uptimeMillis() }
    val isNow: Boolean get() = within(MOMENT_MS)
    /** The app he comes from still covers home. A thing that comes later is seen coming, so it has to move. */
    val isCovered: Boolean get() = within(COVERED_MS)

    /** [spec], or at once. */
    fun <T> spec(spec: FiniteAnimationSpec<T>): FiniteAnimationSpec<T> = if (isNow) snap() else spec

    private fun within(ms: Long) = at?.let { SystemClock.uptimeMillis() - it < ms } == true

    private companion object {
        const val MOMENT_MS = 450L
        const val COVERED_MS = 200L
    }
}

internal val LocalArrival = staticCompositionLocalOf { Arrival() }
