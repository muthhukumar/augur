package com.muthukumar.augur.feature.search

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Text
import dev.tint.Tint
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

internal sealed interface AzRow {
    val key: String

    data class Letter(val letter: Char) : AzRow {
        override val key get() = "letter:$letter"
    }

    /** [first] and [last] under its letter. */
    data class App(val app: AppEntry, val first: Boolean, val last: Boolean) : AzRow {
        override val key get() = "app:${app.key}"
    }
}

/** [apps] under their letters. Every letter comes once: one that comes back in the list joins its own. */
internal class AzList(apps: List<AppEntry>) {
    val rows: List<AzRow>
    val letters: List<Char>
    /** Where each of [letters] is in [rows]. */
    val starts: List<Int>
    /** Every app in [rows], without the letter headings. */
    val apps: List<AppEntry>
    /** Where each of [letters] starts in [apps]. */
    val appStarts: List<Int>

    init {
        val byLetter = apps.groupBy { azLetter(it.label) }
        letters = byLetter.keys.toList()
        starts = byLetter.values.runningFold(0) { at, under -> at + 1 + under.size }.dropLast(1)
        appStarts = byLetter.values.runningFold(0) { at, under -> at + under.size }.dropLast(1)
        this.apps = byLetter.values.flatten()
        rows = byLetter.flatMap { (letter, under) ->
            listOf(AzRow.Letter(letter)) + under.mapIndexed { i, app -> AzRow.App(app, i == 0, i == under.lastIndex) }
        }
    }

    /** Which of [letters] the row at [index] is under; null above the first. */
    fun letterAt(index: Int): Int? = if (index < 0) null else starts.indexOfLast { it <= index }.takeIf { it >= 0 }

    /** Which of [letters] the app at [index] in [apps] is under; null above the first. */
    fun appLetterAt(index: Int): Int? = if (index < 0) null else appStarts.indexOfLast { it <= index }.takeIf { it >= 0 }
}

/** The letter an app is under: its first without accents, upper case; '#' for anything else. */
internal fun azLetter(label: String): Char {
    val c = label.trimStart().firstOrNull() ?: return '#'
    val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
    return base.uppercaseChar().takeIf { it.isLetter() } ?: '#'
}

/** How far apart letters may be drawn: every one when they fit, else every second, third… */
internal fun letterStep(count: Int, height: Float, letterHeight: Float): Int =
    ceil(count * letterHeight / height.coerceAtLeast(1f)).toInt().coerceAtLeast(1)

/** Where the letters are drawn, in pixels from the top. */
private data class Track(val top: Float, val height: Float)

/**
 * The letters that exist, at the edge. Tap one, or drag along them and [onLetter] follows the finger with
 * the letter's index, shown large beside it. A swipe sideways is left alone: from here it is Android's
 * back. The letters keep their places while the finger is down, though
 * the keyboard leaves and there is suddenly more room.
 */
@Composable
internal fun LetterColumn(letters: List<Char>, here: Int?, onStart: () -> Unit, onLetter: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Tint.colors
    val haptics = rememberAugurHaptics()
    val start by rememberUpdatedState(onStart)
    val go by rememberUpdatedState(onLetter)
    var room by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf<Track?>(null) }
    var under by remember { mutableStateOf<Int?>(null) }
    var finger by remember { mutableFloatStateOf(0f) }
    val slot = with(LocalDensity.current) { 26.dp.toPx() }
    fun track(): Track = (slot * letters.size).coerceAtMost(room).let { Track((room - it) / 2, it) }
    val measurer = rememberTextMeasurer()
    val style = Tint.type.label
    val current = under ?: here

    Box(
        modifier.fillMaxHeight().width(LETTERS_WIDTH)
            .onSizeChanged { room = it.height.toFloat() }
            .semantics {
                contentDescription = "Letters"
                stateDescription = current?.let { letters[it].toString() } ?: "Above the letters"
                progressBarRangeInfo = ProgressBarRangeInfo((current ?: 0).toFloat(), 0f..letters.lastIndex.toFloat(), letters.size - 2)
                setProgress { go(it.roundToInt().coerceIn(letters.indices)); true }
            }
            .pointerInput(letters) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val track = track()
                    fun move(y: Float) {
                        finger = y
                        val i = ((y - track.top) / track.height * letters.size).toInt().coerceIn(letters.indices)
                        if (i == under) return
                        under = i
                        haptics.tick()
                        go(i)
                    }
                    var change = down
                    while (change.pressed) {
                        val (x, y) = change.position - down.position
                        if (abs(x) > viewConfiguration.touchSlop && abs(x) > abs(y)) return@awaitEachGesture
                        if (abs(y) > viewConfiguration.touchSlop) break
                        change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    }
                    // A cancelled gesture arrives as a consumed up; Android took the finger.
                    if (!change.pressed && change.isConsumed) return@awaitEachGesture
                    start()
                    if (!change.pressed) {
                        // A tap jumps, without the scrub bubble.
                        move(change.position.y)
                        under = null
                        return@awaitEachGesture
                    }
                    held = track
                    try {
                        while (change.pressed) {
                            change.consume()
                            move(change.position.y)
                            change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        }
                    } finally {
                        under = null
                        held = null
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val track = held ?: track()
            val lineHeight = measurer.measure("M", style).size.height.toFloat()
            val step = letterStep(letters.size, track.height, lineHeight)
            letters.forEachIndexed { i, letter ->
                val y = track.top + (i + .5f) * track.height / letters.size
                val color = if (i == current) c.ink else c.ink2.copy(alpha = .75f)
                if (i % step == 0) {
                    val text = measurer.measure(letter.toString(), style)
                    drawText(text, color, Offset((size.width - text.size.width) / 2, y - text.size.height / 2f))
                } else if (step == 2 || i % step == step / 2 || i == current) {
                    // A thinned letter becomes a dot; the current one is bigger and darker so you still know where you are.
                    drawCircle(
                        if (i == current) c.ink else c.ink3,
                        (if (i == current) 2.dp else 1.dp).toPx(),
                        Offset(size.width / 2, y),
                    )
                }
            }
        }
        under?.let { i ->
            val size = with(LocalDensity.current) { BUBBLE.toPx() }
            Box(
                Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                    .offset { IntOffset(-(BUBBLE + 14.dp).roundToPx(), (finger - size / 2).coerceIn(0f, (room - size).coerceAtLeast(0f)).roundToInt()) }
                    .size(BUBBLE).clip(CircleShape).background(c.accent),
                contentAlignment = Alignment.Center,
            ) { Text(letters[i].toString(), style = Tint.type.pageTitle, color = c.onAccent) }
        }
    }
}

internal val LETTERS_WIDTH = 34.dp
private val BUBBLE = 76.dp
