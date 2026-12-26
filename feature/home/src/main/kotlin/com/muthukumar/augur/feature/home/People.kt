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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Waiter
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.OnGround
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable
import dev.tint.tagHue

internal interface PeopleTouch {
    suspend fun face(w: Waiter, px: Int): Bitmap?
    fun open(w: Waiter)
}

private const val MOST_FACES = 5
private val FACE = 48.dp

/** Who is waiting for an answer, and since when: their faces instead of a number on an app. The longest wait first. */
@Composable
internal fun People(waiters: List<Waiter>, now: Long, touch: PeopleTouch) {
    if (waiters.isEmpty()) return
    val motion = Tint.motion
    OnGround {
        Row(Modifier.testTag("people"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (w in waiters.take(MOST_FACES)) key(w.key) {
                AnimatedVisibility(remember { MutableTransitionState(false) }.apply { targetState = true }, enter = fadeIn(motion.page()) + scaleIn(motion.page(), .8f)) { Face(w, now, touch) }
            }
        }
    }
}

@Composable
private fun Face(w: Waiter, now: Long, touch: PeopleTouch) {
    val px = with(LocalDensity.current) { FACE.roundToPx() }
    val picture by produceState<Bitmap?>(null, w.key, w.note.postTs) { value = touch.face(w, px) }
    val ground = Grounds.deep(tagHue(w.name))
    val since = ago(now - w.sinceTs)
    Column(
        Modifier.pressable { touch.open(w) }.semantics(mergeDescendants = true) { contentDescription = "${w.name} is waiting, $since" }.testTag("waiter:${w.name}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(FACE).clip(CircleShape).background(ground.color), contentAlignment = Alignment.Center) {
            val p = picture
            if (p != null) Image(p.asImageBitmap(), null, Modifier.size(FACE), contentScale = ContentScale.Crop)
            else Text(w.name.trim().take(1).uppercase(), style = Tint.type.cardTitle, color = ground.ink, modifier = Modifier.clearAndSetSemantics { })
        }
        val paper = Grounds.paper
        Text(
            since, style = Tint.type.label.copy(fontSize = Tint.type.label.fontSize * .9f, fontFeatureSettings = "tnum"), color = paper.ink, maxLines = 1,
            modifier = Modifier.offset(y = (-7).dp).clip(CircleShape).background(paper.color).padding(horizontal = 7.dp, vertical = 1.dp).clearAndSetSemantics { },
        )
    }
}
