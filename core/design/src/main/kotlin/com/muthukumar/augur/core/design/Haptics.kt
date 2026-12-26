package com.muthukumar.augur.core.design

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/** What home's gestures feel like. The system's touch-feedback setting is always respected. */
@Stable
class AugurHaptics(private val view: View) {
    private fun perform(constant: Int) { view.performHapticFeedback(constant) }

    /** Something was picked up, or its menu opened. */
    fun longPress() = perform(HapticFeedbackConstants.LONG_PRESS)
    /** It was done: pinned, removed, dropped, dismissed. */
    fun confirm() = perform(HapticFeedbackConstants.CONFIRM)
    /** One step of something with steps: a letter, a cell, the next widget. */
    fun tick() = perform(HapticFeedbackConstants.SEGMENT_TICK)
    /** A swipe passed the point where letting go acts, or came back from it. */
    fun threshold(past: Boolean) =
        perform(if (past) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE)
    /** It didn't work. */
    fun reject() = perform(HapticFeedbackConstants.REJECT)
}

@Composable
fun rememberAugurHaptics(): AugurHaptics {
    val view = LocalView.current
    return remember(view) { AugurHaptics(view) }
}
