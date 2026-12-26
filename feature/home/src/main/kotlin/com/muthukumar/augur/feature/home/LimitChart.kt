package com.muthukumar.augur.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppDays
import com.muthukumar.augur.core.design.Ground
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Tint
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The highest number the line can be dragged to: a little above his busiest day, so the whole of it can be allowed. */
internal fun AppDays.top(): Int = maxOf(ceil((days.maxOfOrNull { it.size } ?: 0) * 1.1f).toInt(), today.size, 10)

/** Where the line waits before he has set a limit: what is usual for him. */
internal fun AppDays.usual(): Int = days.map { it.size }.sorted().let { if (it.isEmpty()) today.size else it[it.size / 2] }.coerceAtLeast(1)

/**
 * How often an app was opened on each of the last days, with a line at his limit: what is over it is faint. He
 * drags the line, or touches the height he wants, and sees at once what it would have meant. [most] null: no limit
 * yet, and the line is only sketched where he usually is.
 */
@Composable
internal fun LimitChart(days: AppDays, most: Int?, ground: Ground, onChange: (Int) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberAugurHaptics()
    val measurer = rememberTextMeasurer()
    val style: TextStyle = Tint.type.rowStrong.copy(fontFeatureSettings = "tnum")
    val top = maxOf(days.top(), most ?: 0)
    val line = most ?: days.usual()
    val change by rememberUpdatedState<(Int) -> Unit> { if (it != most) { haptics.tick(); onChange(it) } }
    val done by rememberUpdatedState(onDone)
    val over = Grounds.over.color
    Canvas(
        modifier.fillMaxWidth().height(148.dp).testTag("limit")
            .semantics {
                contentDescription = "Your daily limit"
                stateDescription = if (most == null) "None" else "$most a day"
                progressBarRangeInfo = ProgressBarRangeInfo(line.toFloat(), 1f..top.toFloat(), 0)
                setProgress { change(it.roundToInt().coerceIn(1, top)); done(); true }
            }
            .pointerInput(top) {
                fun at(y: Float) = ((1f - y / size.height) * top).roundToInt().coerceIn(1, top)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume() // the card doesn't scroll from here
                    change(at(down.position.y))
                    verticalDrag(down.id) { it.consume(); change(at(it.position.y)) }
                    done()
                }
            },
    ) {
        val n = days.days.size.coerceAtLeast(1)
        val gap = 5.dp.toPx()
        val room = 40.dp.toPx() // for the number at the end of the line
        val w = ((size.width - room - gap * (n - 1)) / n).coerceAtMost(28.dp.toPx())
        val round = CornerRadius(minOf(w / 3, 5.dp.toPx()))
        val y = size.height * (1f - line.toFloat() / top)
        days.days.forEachIndexed { i, opens ->
            val x = i * (w + gap)
            val h = size.height * opens.size / top
            if (opens.isEmpty()) return@forEachIndexed
            if (most == null) return@forEachIndexed drawRoundRect(ground.ink, Offset(x, size.height - h), Size(w, h), round)
            drawRoundRect(ground.ink.copy(alpha = .3f), Offset(x, size.height - h), Size(w, h), round)
            val kept = minOf(h, size.height - y)
            drawRoundRect(ground.ink, Offset(x, size.height - kept), Size(w, kept), round)
        }
        val color = if (most == null) ground.ink2 else if (ground.isPaper) over else Color.White
        val dash = if (most == null) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())) else null
        drawLine(color, Offset(0f, y), Offset(size.width - room / 2, y), 2.5.dp.toPx(), pathEffect = dash)
        val knob = Offset(size.width - 17.dp.toPx(), y)
        drawCircle(color, 17.dp.toPx(), knob)
        val text = measurer.measure("$line", style)
        drawText(text, if (color == Color.White) ground.color else if (most == null) ground.color else Color.White, knob - Offset(text.size.width / 2f, text.size.height / 2f))
    }
}
