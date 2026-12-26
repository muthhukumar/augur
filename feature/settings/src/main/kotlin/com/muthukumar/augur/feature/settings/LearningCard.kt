package com.muthukumar.augur.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.LearnStep
import com.muthukumar.augur.core.context.Learned
import com.muthukumar.augur.core.design.Card
import dev.tint.Blank
import dev.tint.Button
import dev.tint.HueMark
import dev.tint.Icons
import dev.tint.MarkScene
import dev.tint.MessageKind
import dev.tint.Stage
import dev.tint.StopScene
import dev.tint.Text
import dev.tint.Tint
import kotlinx.coroutines.delay

/** The least time a step stays up, so it can be read, and how long the result does. */
private const val STEP_MS = 1_000L
private const val RESULT_MS = 2_600L

/**
 * What the last weekly check found; "Learn now" runs the same and plays it here, step by step, then
 * leaves its result behind. The pictures are the page's own data: [learned].
 */
@Composable
internal fun LearningCard(check: CheckWords?, run: LearnRun?, learned: Learned?, onLearn: () -> Unit, onSeen: (LearnRun) -> Unit) = Card {
    Stage(played(run, onSeen), sceneKey = { if (it is LearnScene.Step) it.step::class else it::class }, rest = { LastCheck(check, onLearn) }) { scene ->
        when (scene) {
            is LearnScene.Stopped -> StopScene("Learning stopped", scene.why, "Try again", onLearn, other = "Not now", onOther = { run?.let(onSeen) })
            is LearnScene.Step -> when (val step = scene.step) {
                LearnStep.Reading -> MarkScene("Reading your launches", learned?.let { "${countWords(it.launches, "launch", "launches")} so far" } ?: "All that's in the log") {
                    if (learned != null) DayColumns(learned.days, Modifier.size(200.dp, 56.dp)) else HueMark(Tint.colors.userHue, Icons.Note, size = 56.dp)
                }
                is LearnStep.Fitting -> MarkScene("Learning from ${countWords(step.launches, "launch", "launches")}", "What gave away the app you wanted each time") {
                    val shares = learned?.clues?.let(::clueShares).orEmpty()
                    if (shares.isNotEmpty()) ClueBar(shares, Modifier.size(200.dp, 32.dp)) else HueMark(Tint.colors.userHue, Icons.Spark, size = 56.dp)
                }
                LearnStep.Checking -> MarkScene("Checking on the last 7 days", "Once with what it learned before them, once by habit alone") {
                    if (learned != null) DayColumns(learned.days.takeLast(7), Modifier.size(120.dp, 56.dp)) else HueMark(Tint.colors.userHue, Icons.Chart, size = 56.dp)
                }
                is LearnStep.Done -> {
                    val (title, detail) = doneWords(step)
                    MarkScene(title, detail) { HueMark(MessageKind.Success.hue, Icons.Check, size = 56.dp) }
                }
            }
        }
    }
}

/** The scene to show now: [run]'s own, in order, each long enough to be read. It may be behind the work, never ahead. */
@Composable
private fun played(run: LearnRun?, onSeen: (LearnRun) -> Unit): LearnScene? {
    var id by remember { mutableIntStateOf(run?.id ?: 0) }
    var at by remember { mutableIntStateOf(run?.scenes?.lastIndex ?: -1) }
    LaunchedEffect(run) {
        if (run == null) return@LaunchedEffect
        if (id != run.id) { id = run.id; at = -1 }
        while (at < run.scenes.lastIndex) {
            if (at >= 0) delay(STEP_MS)
            at++
        }
        val last = run.scenes.lastOrNull()
        if (last is LearnScene.Step && last.step is LearnStep.Done) { delay(RESULT_MS); onSeen(run) }
    }
    return run?.scenes?.getOrNull(if (id == run.id) at else 0)
}

@Composable
private fun LastCheck(check: CheckWords?, onLearn: () -> Unit) = Column {
    val c = Tint.colors
    Blank(check, "the last weekly check", Modifier.heightIn(min = 160.dp)) { words ->
        Column {
            words.bars.forEach { bar ->
                Column(Modifier.padding(bottom = 12.dp).semantics(mergeDescendants = true) {}) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (bar.inUse) "${bar.name}, in use" else bar.name, style = Tint.type.label, color = if (bar.inUse) c.ink else c.ink2, modifier = Modifier.weight(1f))
                        Text("${bar.ready}", style = Tint.type.label, color = if (bar.inUse) c.ink else c.ink2)
                    }
                    Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(c.surface2)) {
                        Box(Modifier.fillMaxWidth(bar.ready / 100f).fillMaxHeight().clip(CircleShape).background(if (bar.inUse) c.hue(c.userHue).accent else c.surface3))
                    }
                }
            }
            Text(words.headline, style = if (words.bars.isEmpty()) Tint.type.cardTitle else Tint.type.bodyStrong, modifier = Modifier.padding(top = if (words.bars.isEmpty()) 0.dp else 4.dp))
            Text(words.detail, style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 6.dp))
            Text(words.trained, style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        }
    }
    Button("Learn now", onLearn, Modifier.fillMaxWidth().padding(top = 16.dp), icon = Icons.Spark)
}
