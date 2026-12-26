package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
    if (waiters.isEmpty()) return
    val motion = Tint.motion
    Row(Modifier.testTag("people"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (w in waiters.take(MOST_FACES)) key(w.key) {
            AnimatedVisibility(remember { MutableTransitionState(false) }.apply { targetState = true }, enter = fadeIn(motion.page()) + scaleIn(motion.page(), .8f)) {
                Box(
                    Modifier.size(FACE + 4.dp).pressable { touch.open(w) }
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
