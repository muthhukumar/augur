package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.context.ToCall
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.core.design.wellColor
import dev.tint.Icon
import dev.tint.Text
import dev.tint.Tint
import dev.tint.oklch

internal interface CallTouch {
    suspend fun photo(f: Friend, px: Int): Bitmap?
    fun call(f: Friend)
    fun hold(held: Held)
}

/** How many of the people he chose stand on home at once. */
private const val AT_ONCE = 4
private val CALL = oklch(.6f, .15f, 150f)

/** Whether this is the moment to call them: about now you two usually talk, or their call wasn't answered. */
internal val ToCall.wants: Boolean get() = due || missedTs != null

/**
 * The people he calls, who he chose himself: a tap on a face calls. When it is time for one of them, they open up
 * with their name and a call button, and the others stay beside them, smaller.
 */
@Composable
internal fun CallRow(people: List<ToCall>, touch: CallTouch, modifier: Modifier = Modifier) {
    if (people.isEmpty()) return
    val motion = Tint.motion
    val arrival = LocalArrival.current
    val open = people.firstOrNull { it.wants }
    val shown = listOfNotNull(open) + people.filter { it !== open }.take(AT_ONCE - if (open == null) 0 else 1)
    LookaheadScope {
        Row(modifier.fillMaxWidth().height(56.dp).testTag("callers"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (open == null) 0.dp else 8.dp)) {
            for (p in shown) key(p.friend.key) {
                val there = remember { Animatable(0f) }
                LaunchedEffect(Unit) { there.animateTo(1f, arrival.spec(motion.page())) }
                Box(
                    (if (open == null || p === open) Modifier.weight(1f) else Modifier).gathered().animateBounds(this@LookaheadScope, boundsTransform = { _, _ -> arrival.spec(motion.page()) }).graphicsLayer { alpha = there.value },
                    contentAlignment = Alignment.Center,
                ) { if (p === open) OpenCaller(p, touch) else Caller(p.friend, small = open != null, touch) }
            }
        }
    }
}

@Composable
private fun Caller(f: Friend, small: Boolean, touch: CallTouch) {
    val face = if (small) 40.dp else 46.dp
    Box(Modifier.calls(f, "Call ${f.name}", touch).size(face + 4.dp), contentAlignment = Alignment.Center) {
        Face(f.name, face, f.key, Modifier.border(1.dp, Color.White.copy(alpha = .35f), CircleShape)) { touch.photo(f, it) }
        FaceBadge(AugurIcons.Call, if (small) 17.dp else 20.dp, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun OpenCaller(p: ToCall, touch: CallTouch) {
    val f = p.friend
    val missed = p.missedTs != null
    Row(
        Modifier.calls(f, if (missed) "Call ${f.name} back, you missed their call" else "Call ${f.name}, about when you usually talk", touch)
            .fillMaxWidth().clip(CircleShape).background(wellColor()).padding(5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Face(f.name, 46.dp, f.key) { touch.photo(f, it) }
        Column(Modifier.weight(1f)) {
            Text(f.name, style = Tint.type.rowStrong, color = Tint.colors.ink, maxLines = 1)
            if (missed) Text("Missed call", style = Tint.type.caption, color = Tint.colors.ink, maxLines = 1)
        }
        Box(Modifier.size(46.dp).clip(CircleShape).background(CALL), contentAlignment = Alignment.Center) { Icon(AugurIcons.Call, tint = Color.White, size = 20.dp) }
    }
}

@Composable
private fun Modifier.calls(f: Friend, words: String, touch: CallTouch): Modifier {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    return then(bounds.modifier)
        .holdable(onTap = { touch.call(f) }, onHold = { haptics.longPress(); touch.hold(Held.Person(f, bounds.value)) })
        .semantics(mergeDescendants = true) { contentDescription = words }.testTag("caller:${f.key}")
}
