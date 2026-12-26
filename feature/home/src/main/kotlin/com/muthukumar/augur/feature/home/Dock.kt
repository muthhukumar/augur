package com.muthukumar.augur.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.Tint
import dev.tint.pressable

/**
 * The dock: the apps you put there, which never change on their own. They look like every other app on the glass. An
 * app carried from the row or from another slot lights up the slot it would land in.
 */
@Composable
internal fun Dock(
    apps: List<AppEntry?>,
    lit: Set<String>,
    news: (String) -> AppNews,
    drag: DockDrag,
    touch: HomeTouch,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth().testTag("dock")) {
        val size = min(maxWidth / apps.size.coerceAtLeast(1), DISC_CELL)
        Row(Modifier.fillMaxWidth()) {
            apps.forEachIndexed { slot, app ->
                DisposableEffect(slot) { onDispose { drag.forget(slot) } }
                val under by animateColorAsState(Tint.colors.ink.copy(alpha = if (drag.over == slot) .22f else 0f), label = "slot")
                Box(Modifier.weight(1f).height(DISC_CELL).then(drag.target(slot)).gathered().drawBehind { drawCircle(under) }, contentAlignment = Alignment.Center) {
                    if (app == null) EmptySlot(slot, size * .8f) { touch.chooseDockApp(slot) }
                    else Docked(app, slot, size, lit = app.pkg in lit, news(app.pkg), carried = drag.item?.slot == slot, touch)
                }
            }
        }
    }
}

@Composable
private fun Docked(app: AppEntry, slot: Int, size: Dp, lit: Boolean, news: AppNews, carried: Boolean, touch: HomeTouch) {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    Box(
        Modifier.fillMaxSize()
            .holdable(
                onTap = { touch.open(app, slot, bounds.value) },
                onHold = { haptics.longPress(); touch.hold(Held.App(app, bounds.value, slot = slot)) },
                onCarry = { touch.carry(Carried(app, slot = slot), it.x, it.y) },
                onMove = { touch.carry(Carried(app, slot = slot), it.x, it.y) },
                onDrop = { touch.letGo(land = true) },
                onCancel = { touch.letGo(land = false) },
            )
            .semantics {
                contentDescription = discWords(app.label, news.waiting) + ", dock"
                news.limit?.let { stateDescription = it.words }
            }
            .testTag("dock:${app.pkg}")
            .graphicsLayer { alpha = if (carried) .4f else 1f },
        contentAlignment = Alignment.Center,
    ) { AppDisc(app, null, lit, news.limit, waiting = news.waiting > 0, touch, bounds.modifier, size) }
}

@Composable
private fun EmptySlot(slot: Int, size: Dp, onClick: () -> Unit) {
    val ink = Tint.colors.ink
    Box(
        Modifier.size(size)
            .drawBehind {
                drawCircle(ink.copy(alpha = .4f), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
            }
            .pressable(onClick = onClick)
            .semantics { contentDescription = "Empty dock slot ${slot + 1}. Choose an app." },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Plus, tint = ink.copy(alpha = .8f), size = 20.dp) }
}
