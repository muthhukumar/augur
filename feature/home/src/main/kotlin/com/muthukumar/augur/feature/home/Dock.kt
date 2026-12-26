package com.muthukumar.augur.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable

/**
 * The dock: the apps you put there, which never change on their own. An app carried from the row or
 * from another slot lights up the slot it would land in.
 */
@Composable
internal fun Dock(
    apps: List<AppEntry?>,
    labels: Boolean,
    waiting: (String) -> Int,
    drag: DockDrag,
    touch: HomeTouch,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth().testTag("dock")) {
        val cell = maxWidth / apps.size.coerceAtLeast(1)
        val icon = (cell - 12.dp).coerceIn(36.dp, 54.dp)
        Row(Modifier.fillMaxWidth()) {
            apps.forEachIndexed { slot, app ->
                DisposableEffect(slot) { onDispose { drag.forget(slot) } }
                val lit by animateColorAsState(Tint.colors.ink.copy(alpha = if (drag.over == slot) .22f else 0f), label = "slot")
                Column(
                    Modifier.weight(1f).then(drag.target(slot)),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(Modifier.clip(CircleShape).background(lit).padding(6.dp), contentAlignment = Alignment.Center) {
                        if (app == null) EmptySlot(slot, icon) { touch.chooseDockApp(slot) }
                        else DockApp(app, slot, icon, waiting(app.pkg), carried = drag.item?.slot == slot, touch)
                    }
                    if (labels) Text(
                        app?.label.orEmpty(), style = Tint.type.label.onWallpaper(), color = Tint.colors.ink, maxLines = 1, align = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DockApp(app: AppEntry, slot: Int, size: Dp, waiting: Int, carried: Boolean, touch: HomeTouch) {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    Box(
        bounds.modifier
            .holdable(
                onTap = { touch.open(app, slot, bounds.value) },
                onHold = { haptics.longPress(); touch.hold(Held.App(app, bounds.value, slot = slot)) },
                onCarry = { touch.carry(Carried(app, slot = slot), it.x, it.y) },
                onMove = { touch.carry(Carried(app, slot = slot), it.x, it.y) },
                onDrop = { touch.letGo(land = true) },
                onCancel = { touch.letGo(land = false) },
            )
            .semantics { contentDescription = tileWords(app.label, waiting) + ", dock" }
            .testTag("dock:${app.pkg}")
            .graphicsLayer { alpha = if (carried) .4f else 1f },
    ) {
        AppIcon(app.key, size) { touch.icon(app, it) }
        // Which app it is about; who it is, home says with their faces.
        if (waiting > 0) Dot(Tint.colors.ink, Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp).border(2.dp, Tint.colors.bg, CircleShape))
    }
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
