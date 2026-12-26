package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Waiter
import com.muthukumar.augur.core.design.Grounds
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable
import dev.tint.tagHue

internal interface PeopleTouch {
    suspend fun face(w: Waiter, px: Int): Bitmap?
    fun open(w: Waiter)
}

private const val MOST_FACES = 5
private val FACE = 48.dp

/** Who is waiting for an answer: their faces instead of a number on an app. The longest wait first. */
@Composable
internal fun People(waiters: List<Waiter>, now: Long, touch: PeopleTouch) {
    // Who has his answer fades where he stood, and the others close up.
    val there = remember { mutableStateListOf<Pair<Waiter, MutableTransitionState<Boolean>>>() }
    val still = LocalArrival.current.isCovered
    Snapshot.withoutReadObservation {
        val shown = waiters.take(MOST_FACES)
        there.removeAll { (w, t) -> shown.none { it.key == w.key } && (still || t.isIdle && !t.currentState) }
        there.forEachIndexed { i, (w, t) -> val new = shown.firstOrNull { it.key == w.key }; t.targetState = new != null; if (new != null && new != w) there[i] = new to t }
        for (w in shown) if (there.none { it.first.key == w.key }) there += w to MutableTransitionState(still).apply { targetState = true }
    }
    if (there.isEmpty()) return
    val motion = Tint.motion
    Row(Modifier.testTag("people")) {
        for ((w, there) in there) key(w.key) {
            AnimatedVisibility(
                there, enter = fadeIn(motion.page()) + scaleIn(motion.page(), .8f) + expandHorizontally(motion.page(), clip = false),
                exit = fadeOut(motion.page()) + scaleOut(motion.page(), .8f) + shrinkHorizontally(motion.page(), clip = false),
            ) {
                Box(
                    Modifier.padding(end = 16.dp).size(FACE + 4.dp).pressable(enabled = there.targetState) { touch.open(w) }
                        .semantics(mergeDescendants = true) { contentDescription = "${w.name} is waiting, ${ago(now - w.sinceTs)}" }.testTag("waiter:${w.name}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Face(w.name, FACE, w.key, version = w.note.postTs) { touch.face(w, it) }
                    FaceBadge(Icons.Chat, 21.dp, Modifier.align(Alignment.BottomEnd))
                }
            }
        }
    }
}

/** Someone's picture, or their initial while there is none. [version] changes when the picture may have. */
@Composable
internal fun Face(name: String, size: Dp, key: String, modifier: Modifier = Modifier, version: Long = 0, load: suspend (px: Int) -> Bitmap?) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val picture by produceState<Bitmap?>(null, key, version, px) { value = load(px) }
    val ground = Grounds.deep(tagHue(name))
    Box(modifier.size(size).clip(CircleShape).background(ground.color), contentAlignment = Alignment.Center) {
        val p = picture
        if (p != null) Image(p.asImageBitmap(), null, Modifier.size(size), contentScale = ContentScale.Crop)
        else Text(name.trim().take(1).uppercase(), style = Tint.type.cardTitle, color = ground.ink, modifier = Modifier.clearAndSetSemantics { })
    }
}

/** What a tap on a face does, in its corner. */
@Composable
internal fun FaceBadge(does: TintIcon, size: Dp, modifier: Modifier = Modifier) =
    Box(modifier.size(size).clip(CircleShape).background(Grounds.paper.color), contentAlignment = Alignment.Center) { Icon(does, tint = Grounds.paper.ink, size = size * .58f) }
