package com.muthukumar.augur.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.DayReady
import com.muthukumar.augur.core.context.WeekHour
import com.muthukumar.augur.engine.Clue
import com.muthukumar.augur.engine.RhythmGeometry
import com.muthukumar.augur.engine.RhythmStyle
import com.muthukumar.augur.engine.RhythmWeek
import dev.tint.Text
import dev.tint.Tint
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A column per day: as tall as the apps you looked for, filled as far as they were already there. With
 * [selected] the other days step back. It is a picture only; [readUnderFinger] makes one that can be read.
 */
@Composable
internal fun DayColumns(days: List<DayReady>, modifier: Modifier = Modifier, selected: Int? = null) {
    val c = Tint.colors
    val filled = c.hue(c.userHue).accent
    Canvas(modifier.clearAndSetSemantics {}) {
        val most = days.maxOf { it.wanted }.coerceAtLeast(1)
        val gap = minOf(3.dp.toPx(), size.width / days.size * .3f)
        val w = (size.width - gap * (days.size - 1)) / days.size
        val round = CornerRadius(minOf(w / 2, 5.dp.toPx()))
        days.forEachIndexed { i, day ->
            val x = i * (w + gap)
            val dim = if (selected == null || selected == i) 1f else .35f
            val h = (size.height * day.wanted / most).coerceAtLeast(3.dp.toPx())
            drawRoundRect(c.surface3, Offset(x, size.height - h), Size(w, h), round, alpha = dim)
            val part = h * day.ready / day.wanted.coerceAtLeast(1)
            if (part > 0) drawRoundRect(filled, Offset(x, size.height - part), Size(w, part), round, alpha = dim)
        }
    }
}

/**
 * Tells what is under the finger: at a tap, and along a drag that starts sideways, so the page still
 * scrolls. TalkBack steps through the [count] things like a slider, hearing [describe].
 */
@Composable
internal fun Modifier.readUnderFinger(name: String, count: Int, current: Int?, describe: (Int) -> String, at: (Float, Float) -> Int, onRead: (index: Int, tapped: Boolean) -> Unit): Modifier {
    val read by rememberUpdatedState(onRead)
    val index by rememberUpdatedState(at)
    return clearAndSetSemantics {
        contentDescription = name
        stateDescription = current?.let(describe) ?: "Nothing picked"
        progressBarRangeInfo = ProgressBarRangeInfo((current ?: 0).toFloat(), 0f..(count - 1).toFloat(), count - 2)
        setProgress { read(it.roundToInt().coerceIn(0, count - 1), false); true }
    }.pointerInput(count) {
        fun of(p: Offset) = index((p.x / size.width).coerceIn(0f, .9999f), (p.y / size.height).coerceIn(0f, .9999f))
        awaitEachGesture {
            val down = awaitFirstDown()
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (start == null) {
                val up = currentEvent.changes.firstOrNull { it.id == down.id }
                if (up?.changedToUp() == true) { up.consume(); read(of(up.position), true) }
                return@awaitEachGesture
            }
            read(of(start.position), false)
            drag(start.id) { read(of(it.position), false); it.consume() }
        }
    }
}

private val HourRow = 22.dp

/** Your week, a day to a line and an hour to a cell: the hue of the app opened most then, stronger with more opens. */
@Composable
internal fun WeekMap(week: List<WeekHour>, hueOf: (String) -> Float?, selected: Int?, describe: (Int) -> String, onRead: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Tint.colors
    val colors = week.map { h -> h.pkg?.let { pkg -> hueOf(pkg)?.let { c.hue(it).mark } ?: c.ink2 } ?: c.surface2 }
    val most = sqrt(week.maxOf { it.opens }.coerceAtLeast(1).toFloat())
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.clearAndSetSemantics {}) {
            DayOfWeek.entries.forEach {
                Box(Modifier.height(HourRow), contentAlignment = Alignment.CenterStart) {
                    Text(it.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = Tint.type.label, color = c.ink2, maxLines = 1)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Canvas(
                Modifier.fillMaxWidth().height(HourRow * 7).readUnderFinger(
                    "Your week, hour by hour", week.size, selected, describe, at = { x, y -> (y * 7).toInt() * 24 + (x * 24).toInt() },
                ) { hour, _ -> onRead(hour) },
            ) {
                val w = size.width / 24
                val h = size.height / 7
                val gap = 2.dp.toPx()
                val round = CornerRadius(3.dp.toPx())
                week.forEachIndexed { i, hour ->
                    val at = Offset(i % 24 * w + gap / 2, i / 24 * h + gap / 2)
                    val cell = Size(w - gap, h - gap)
                    drawRoundRect(colors[i], at, cell, round, alpha = if (hour.opens == 0) 1f else .25f + .75f * sqrt(hour.opens.toFloat()) / most)
                    if (i == selected) drawRoundRect(c.ink, at - Offset(gap / 2, gap / 2), Size(w, h), CornerRadius(4.dp.toPx()), Stroke(2.dp.toPx()))
                }
            }
            Row(Modifier.padding(top = 6.dp).clearAndSetSemantics {}) {
                listOf("00", "06", "12", "18").forEach { Text(it, style = Tint.type.label, color = c.ink3, modifier = Modifier.weight(1f)) }
            }
        }
    }
}

/** The colour each kind of clue has wherever it is drawn. */
internal val Clue.hue: Float
    get() = when (this) {
        Clue.HABIT -> 265f
        Clue.BEFORE -> 35f
        Clue.TIME -> 85f
        Clue.PLACE -> 150f
    }

/** One bar, cut into each clue's share. */
@Composable
internal fun ClueBar(shares: List<ClueShare>, modifier: Modifier = Modifier) {
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        shares.filter { it.percent > 0 }.forEach { s ->
            key(s.clue) { Box(Modifier.weight(s.share).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Tint.colors.hue(s.clue.hue).mark)) }
        }
    }
}

/** How sure another app has to be to take a place, next to the app that has it. */
@Composable
internal fun PlaceBars(stickiness: Double, most: Double, modifier: Modifier = Modifier) {
    val c = Tint.colors
    Column(modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LengthBar("The app in the row", (1 / most).toFloat(), c.surface3)
        LengthBar("Another app needs", (stickiness / most).toFloat(), c.hue(c.userHue).accent)
    }
}

@Composable
private fun LengthBar(name: String, share: Float, color: Color) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    Text(name, style = Tint.type.label, color = Tint.colors.ink2)
    Box(Modifier.fillMaxWidth(share).height(12.dp).clip(RoundedCornerShape(6.dp)).background(color))
}

/** The rhythm wallpaper in small: a tick for each hour of the week, longer with more opens, and now marked. */
@Composable
internal fun RhythmPicture(week: RhythmWeek, style: RhythmStyle, now: Int, modifier: Modifier = Modifier) {
    val ink = Tint.colors.ink
    Canvas(modifier.clearAndSetSemantics {}) {
        val radius = size.minDimension / 2 / RhythmGeometry.OUTER_RATIO
        val longest = radius * RhythmGeometry.TICK_RATIO
        val shortest = 2.dp.toPx()
        fun point(r: Float, deg: Float) = RhythmGeometry.point(center.x, center.y, r, deg).let { Offset(it.first, it.second) }
        for (h in 0 until RhythmWeek.HOURS) {
            val level = if (week.empty) 0f else week.levels[h]
            val deg = RhythmGeometry.angleOf(h, style)
            val alpha = if (h == now) 1f else if (level == 0f) .2f else .35f + .45f * level
            drawLine(ink, point(radius, deg), point(radius + shortest + (longest - shortest) * level, deg), 1.5.dp.toPx(), alpha = alpha)
        }
        drawCircle(ink, 2.5.dp.toPx(), point(radius + longest + 5.dp.toPx(), RhythmGeometry.angleOf(now, style)))
    }
}
