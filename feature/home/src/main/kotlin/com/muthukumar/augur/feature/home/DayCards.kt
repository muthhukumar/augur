package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.context.Todo
import com.muthukumar.augur.core.design.Ground
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable
import kotlinx.coroutines.launch

/** What closing the day is told to do next. */
internal enum class CloseTap { BEGIN, MOVE_AGAIN, LEAVE_TASKS, SET_ALARM, NO_ALARM, ALLOW, STAY_LOUD }

/** What he does with his own day on home. */
internal interface DayTouch {
    fun finish(task: Now.Do)
    fun undo(task: Now.Do)
    fun back(task: Now.Do, at: BackWhen)
    /** False when it wasn't saved. */
    suspend fun choose(task: Todo): Boolean
    fun close(tap: CloseTap)
    /** Colour and sound come back. */
    fun wake()

    /** The people who still ring at night, and the apps that don't. */
    fun loud(): List<Friend>
    fun hushed(): List<AppEntry>
    suspend fun photo(f: Friend, px: Int): Bitmap?
}

/** When could this come back? The answers stand under the task they are about. */
@Composable
internal fun ColumnScope.GiveBack(open: Boolean, now: Now.Do, ground: Ground, touch: DayTouch) {
    val motion = Tint.motion
    AnimatedVisibility(open, enter = fadeIn(motion.page()) + expandVertically(motion.page()), exit = fadeOut(motion.page()) + shrinkVertically(motion.page())) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Text("Give it back", style = Tint.type.label, color = ground.ink2)
            FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in now.backs) Go(b.label, ground, quiet = true) { touch.back(now, b) }
            }
        }
    }
}

/** What there is to do about a task, and with what he just did to it. */
@Composable
internal fun DoActions(now: Now.Do, ground: Ground, touch: DayTouch, asking: Boolean, onAsk: () -> Unit) {
    when (now.mark) {
        null -> {
            IconButton(if (asking) Icons.Close else Icons.Clock, if (asking) "Not now" else "Give it back later", onAsk, size = 40.dp, tint = ground.ink2)
            Go("Done", ground) { touch.finish(now) }
        }
        Mark.Saving -> Unit
        is Mark.Done, is Mark.Back -> Go("Undo", ground, quiet = true) { touch.undo(now) }
        Mark.Failed -> Go("Try again", ground) { touch.finish(now) }
    }
}

/** Today's tasks to choose from: the one he taps gets the star, once Northstar has it. */
@Composable
internal fun Choices(now: Now.Choose, ground: Ground, touch: DayTouch) {
    var chosen by remember(now.day) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (task in now.tasks) {
            val on = chosen == task.id
            Row(
                Modifier.fillMaxWidth().pressable(enabled = chosen == null, scale = .98f) { chosen = task.id; scope.launch { if (!touch.choose(task)) chosen = null } }
                    .testTag("choose:${task.id}").clip(RoundedCornerShape(14.dp)).background(ground.ink.copy(alpha = if (on) .24f else .1f)).heightIn(min = 46.dp).padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Icon(if (on) Icons.StarFilled else Icons.Star, tint = if (on) ground.ink else ground.ink2, size = 18.dp)
                Text(task.title, style = Tint.type.rowStrong, color = ground.ink, maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** A card's button: filled for what most want, [quiet] for the rest. */
@Composable
internal fun Go(text: String, ground: Ground, modifier: Modifier = Modifier, quiet: Boolean = false, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 40.dp).pressable(onClick = onClick).clip(CircleShape).background(if (quiet) ground.ink.copy(alpha = .16f) else ground.ink).padding(horizontal = 17.dp),
    contentAlignment = Alignment.Center,
) { Text(text, style = Tint.type.button.copy(fontSize = Tint.type.row.fontSize), color = if (quiet) ground.ink else ground.color, maxLines = 1) }
