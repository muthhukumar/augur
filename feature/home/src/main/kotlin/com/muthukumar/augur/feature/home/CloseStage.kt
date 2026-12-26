package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AppSign
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Disc
import com.muthukumar.augur.core.design.Ground
import com.muthukumar.augur.core.design.glassDisc
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.oklch
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** How high a scene is, where there is room for it. */
private val SCENE_HEIGHT = 244.dp
private val SCENE_LEAST = 186.dp
private val PADDING = 20.dp
private val ANSWER_HEIGHT = 50.dp
private val ANSWER_GAP = 14.dp
private const val DAY_MINUTES = 24 * 60

/** Closing the day: one card, and in it what is happening right now, drawn as what it is. A question stops it. */
@Composable
internal fun Stage(c: Closing, ground: Ground, room: Dp, touch: NowTouch) {
    val motion = Tint.motion
    val rise = with(LocalDensity.current) { 10.dp.roundToPx() }
    val answers = when (c.scene) {
        Scene.NOT_MOVED -> listOf("Try again" to CloseTap.MOVE_AGAIN, "Leave them" to CloseTap.LEAVE_TASKS)
        Scene.NO_ALARM -> listOf((if (c.alarmFailed) "Try again" else "Set ${c.offer}") to CloseTap.SET_ALARM, "No alarm" to CloseTap.NO_ALARM)
        Scene.NOT_ALLOWED -> listOf("Allow" to CloseTap.ALLOW, "Stay loud" to CloseTap.STAY_LOUD)
        else -> emptyList()
    }
    // As high as there is room for, so that it never covers who is waiting; the same for every scene, so nothing jumps.
    val height = (room - PADDING * 2 - ANSWER_HEIGHT - ANSWER_GAP).coerceIn(SCENE_LEAST, SCENE_HEIGHT)
    Column(Modifier.fillMaxWidth().padding(PADDING)) {
        AnimatedContent(
            // Moving and moved are one scene: the task goes across in it.
            c.scene, Modifier.fillMaxWidth().height(height),
            transitionSpec = { (fadeIn(motion.page()) + slideInVertically(motion.page()) { rise }) togetherWith (fadeOut(motion.page()) + slideOutVertically(motion.page()) { -rise }) },
            label = "scene",
        ) { scene ->
            Column(Modifier.fillMaxWidth().height(height)) {
                when (scene) {
                    Scene.MOVE -> {
                        Head(if (c.moved == true) "Moved to ${c.next}" else "Moving to ${c.next}", if (c.moved == true) "Saved in Northstar" else "Saving it in Northstar", ground)
                        Moving(c, ground)
                    }
                    Scene.NOT_MOVED -> { Head("Northstar didn’t save it", "Your tasks are still where they were", ground); Moving(c, ground) }
                    Scene.ALARM -> { Head("Alarm at ${c.alarm}", "${c.sleep} from now", ground); Dial(c, ground) }
                    Scene.NO_ALARM -> { Head("No alarm for tomorrow", if (c.alarmFailed) "The clock app didn’t set it" else "Nothing would wake you", ground); Dial(c, ground) }
                    Scene.NOT_ALLOWED -> { Head("Augur may not turn the phone quiet", "Android asks you once, under Do Not Disturb", ground); Hushed(false, touch) }
                    Scene.QUIET -> { Head("Quiet until ${c.until}", "People in your contacts still ring", ground); Hushed(true, touch) }
                    Scene.COLOURS -> { Head("Colours off", "Until ${c.until}", ground); Fading() }
                    Scene.GOOD_NIGHT -> { Head("Good night", null, ground); Done(c, ground) }
                }
            }
        }
        val asked = remember { Asked(answers) }
        if (answers.isNotEmpty()) asked.answers = answers
        AnimatedVisibility(answers.isNotEmpty(), enter = fadeIn(motion.page()) + expandVertically(motion.page()), exit = fadeOut(motion.page()) + shrinkVertically(motion.page())) {
            Row(Modifier.fillMaxWidth().padding(top = ANSWER_GAP), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                asked.answers.forEachIndexed { i, (text, tap) -> Go(text, ground, Modifier.weight(1f).height(ANSWER_HEIGHT), quiet = i > 0) { if (answers.isNotEmpty()) touch.close(tap) } }
            }
        }
    }
}

/** The last answers there were, until they are out of sight. */
private class Asked(var answers: List<Pair<String, CloseTap>>)

/** It waits for him, because something went wrong. */
internal val Closing.asks: Boolean get() = scene == Scene.NOT_MOVED || scene == Scene.NO_ALARM

/** After midnight the day he closes was yesterday. */
private val Closing.late: Boolean get() = startMinute < DAY_MINUTES / 2
private val Closing.next: String get() = if (late) "today" else "tomorrow"

@Composable
private fun Head(title: String, detail: String?, ground: Ground) {
    Text(title, style = Tint.type.sectionTitle, color = ground.ink, maxLines = 2, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (detail != null) Text(detail, style = Tint.type.caption, color = ground.ink2, maxLines = 2, modifier = Modifier.padding(top = 3.dp))
}

/** Today on the left, tomorrow on the right: what is left goes across when Northstar has it. */
@Composable
private fun ColumnScope.Moving(c: Closing, ground: Ground) {
    val across by animateFloatAsState(if (c.moved == true) 1f else 0f, tween(600), label = "across")
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(top = 14.dp).clearAndSetSemantics { }) {
        val half = (maxWidth - 10.dp) / 2
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (day in if (c.late) listOf("Yesterday", "Today") else listOf("Today", "Tomorrow")) Box(
                Modifier.width(half).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(ground.ink.copy(alpha = .08f)).padding(horizontal = 12.dp, vertical = 10.dp),
            ) { Text(day, style = Tint.type.label, color = ground.ink2) }
        }
        Column(Modifier.offset(x = 8.dp + (half + 10.dp) * across, y = 36.dp).width(half - 16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val lines = ((this@BoxWithConstraints.maxHeight - 36.dp) / LINE).toInt().coerceIn(1, SHOWN)
            val fit = if (c.tasks.size > lines) lines - 1 else c.tasks.size
            for (task in c.tasks.take(fit)) Text(
                task.title, style = Tint.type.label, color = NOTE_INK, maxLines = 1,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NOTE).padding(horizontal = 10.dp, vertical = 8.dp),
            )
            if (c.tasks.size > fit) Text(if (fit == 0) "${c.tasks.size} tasks" else "and ${c.tasks.size - fit} more", style = Tint.type.label, color = ground.ink2, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

/** The clock goes from now to the alarm; without one it has no hands. */
@Composable
private fun ColumnScope.Dial(c: Closing, ground: Ground) {
    val at = remember { Animatable(c.startMinute.toFloat()) }
    LaunchedEffect(c.alarmMinute, c.alarm) {
        if (c.alarm != null) at.animateTo(c.startMinute + Math.floorMod(c.alarmMinute - c.startMinute, DAY_MINUTES).toFloat(), tween(TURN_MS))
    }
    Box(Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.sizeIn(maxWidth = 160.dp, maxHeight = 160.dp).aspectRatio(1f)) {
            val r = size.minDimension / 2 - 3.dp.toPx()
            drawCircle(ground.ink.copy(alpha = if (c.alarm == null) .6f else .24f), r, style = Stroke(3.dp.toPx(), pathEffect = if (c.alarm == null) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 9.dp.toPx())) else null))
            if (c.alarm != null) {
                fun hand(turn: Float, length: Float, width: Float) {
                    val a = turn * 2 * PI.toFloat() - PI.toFloat() / 2
                    drawLine(ground.ink, center, center + Offset(cos(a), sin(a)) * (r * length), width, StrokeCap.Round)
                }
                hand(at.value / 720f, .5f, 7.dp.toPx())
                hand(at.value / 60f, .76f, 4.5f.dp.toPx())
            }
        }
    }
}

/** His people stay; the apps he uses step back. */
@Composable
private fun ColumnScope.Hushed(quiet: Boolean, touch: NowTouch) {
    val people = remember { touch.loud().take(4) }
    val apps = remember { touch.hushed().take(4) }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(quiet) { if (quiet) { delay(TURN_AFTER_MS); on = true } }
    val back by animateFloatAsState(if (on) 1f else 0f, tween(FADE_MS), label = "hushed")
    Column(Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        if (people.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
            for (f in people) Face(f.name, 54.dp, f.key) { touch.photo(f, it) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
            for (app in apps) Box(Modifier.graphicsLayer { alpha = 1f - .78f * back; scaleX = 1f - .16f * back; scaleY = scaleX }) { Hush(app, touch) }
        }
    }
}

@Composable
private fun Hush(app: AppEntry, touch: NowTouch) {
    val disc = Disc.of(rememberAppHue(app.key) { touch.icon(app, it) }, dark = true)
    Box(Modifier.size(54.dp).drawBehind { glassDisc(disc.hi, disc.low, size.minDimension / 2) }, contentAlignment = Alignment.Center) {
        AppSign(app.key, 23.dp, disc.ink, load = { touch.sign(app, it) }) { AppIcon(app.key, 23.dp) { touch.icon(app, it) } }
    }
}

/** The colours go, one after the other. */
@Composable
private fun ColumnScope.Fading() {
    val gone = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(TURN_AFTER_MS); gone.animateTo(1f, tween(FADE_MS * 2)) }
    Column(Modifier.fillMaxWidth().weight(1f).padding(top = 16.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in 0..1) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0..3) {
                val n = row * 4 + i
                Canvas(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp))) {
                    val part = (gone.value * 2f - n / 8f).coerceIn(0f, 1f)
                    drawRect(lerp(oklch(.62f, .14f, HUES[n]), oklch(.62f, 0f, 0f), part))
                }
            }
        }
    }
}

/** What was really done, and what wasn't. */
@Composable
private fun ColumnScope.Done(c: Closing, ground: Ground) {
    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
        val moved = c.tasks.size
        if (moved > 0) {
            val what = if (moved == 1) c.tasks.first().title else "$moved tasks"
            Line(Icons.Check, if (c.moved == true) "$what, ${c.next}" else "$what, not moved", ground)
        }
        Line(AugurIcons.Alarm, c.alarm?.let { "Alarm at $it" } ?: "No alarm", ground)
        Line(if (c.quiet == true) Icons.BellOff else Icons.Bell, if (c.quiet == true) "Quiet until ${c.until}" else "Not quiet", ground)
        if (c.quiet == true) Line(AugurIcons.Moon, "Colours off until then", ground)
    }
}

@Composable
private fun Line(icon: TintIcon, text: String, ground: Ground) = Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
    Icon(icon, tint = ground.ink2, size = 20.dp)
    Text(text, style = Tint.type.rowStrong, color = ground.ink, maxLines = 1)
}

/** A task as a paper note, which goes from one day to the next. */
private val NOTE = oklch(.78f, .13f, 82f)
private val NOTE_INK = oklch(.24f, .05f, 82f)
private val HUES = floatArrayOf(18f, 45f, 80f, 100f, 140f, 175f, 235f, 265f)
private const val SHOWN = 3
/** A note, and the gap to the next. */
private val LINE = 38.dp
private const val TURN_MS = 900
private const val TURN_AFTER_MS = 420L
private const val FADE_MS = 450
