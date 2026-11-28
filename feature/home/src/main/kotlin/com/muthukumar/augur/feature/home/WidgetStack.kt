package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.graphics.drawable.Drawable
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.homeGlass
import com.muthukumar.augur.core.design.homeTextStyle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val STACK_RADIUS = 22.dp

/**
 * One hosted widget at a time, full width, as tall as the widget (max 220 dp). Horizontal swipe
 * follows the finger (drag spring) and snaps to the next widget; long-press opens the widget menu.
 * On each return home ([visit]) the stack shows the widget ranked first for this moment ([best]);
 * a pinned widget overrides the ranking until its pin runs out.
 */
@Composable
fun WidgetStack(vm: HomeViewModel, widgets: List<StackWidget>, now: Long, visit: Int, best: () -> Int?, onAdd: () -> Unit) {
    val haptics = rememberAugurHaptics()
    if (widgets.isEmpty()) {
        LaunchedEffect(Unit) { vm.widgetShown(null) }
        EmptyStack(onAdd)
        return
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val pinned = widgets.indexOfFirst { (it.pinnedUntil ?: 0) > now }
    // Spec: a pinned widget overrides the order until pinnedUntil (now ticks on return home and each minute).
    LaunchedEffect(pinned, now) { if (pinned >= 0) index = pinned }
    // Otherwise the top-ranked widget, chosen on return home only: the stack never reorders while visible.
    LaunchedEffect(visit) {
        val top = best()
        if (pinned < 0) widgets.indexOfFirst { it.id == top }.takeIf { it >= 0 }?.let { index = it }
    }
    if (index >= widgets.size) index = 0
    val current = widgets[index]
    LaunchedEffect(current.id) { vm.widgetShown(current) }

    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var menuFor by remember { mutableStateOf<StackWidget?>(null) }
    val motion = Augur.motion
    val density = LocalDensity.current

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = AugurSize.gutter)
                .semantics {
                    contentDescription = "${current.label} widget, ${index + 1} of ${widgets.size}"
                    customActions = listOf(
                        CustomAccessibilityAction("Next widget") {
                            index = (index + 1) % widgets.size
                            true
                        },
                        CustomAccessibilityAction("Widget menu") {
                            menuFor = current
                            true
                        },
                    )
                },
        ) {
            val widthPx = constraints.maxWidth.toFloat()
            val widthDp = with(density) { widthPx.toDp() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(motion.gentle())
                    .height(current.heightDp.dp)
                    .offset { IntOffset(offset.value.roundToInt(), 0) }
                    .graphicsLayer { alpha = 1f - (abs(offset.value) / widthPx).coerceIn(0f, 1f) * 0.6f }
                    .clip(RoundedCornerShape(STACK_RADIUS)),
            ) {
                // AndroidView keeps its first view, so each widget gets its own node.
                androidx.compose.runtime.key(current.id) {
                HostedWidget(
                    w = current,
                    vm = vm,
                    widthDp = widthDp.value,
                    gestures = object : WidgetGestures {
                        override fun onLongPress(appWidgetId: Int) {
                            haptics.longPress()
                            menuFor = current
                        }

                        override fun onDrag(dx: Float) {
                            // One widget: rubber-band instead of moving freely.
                            val v = if (widgets.size > 1) dx else dx * 0.25f
                            scope.launch { offset.snapTo(v) }
                        }

                        override fun onDragEnd(velocityX: Float) {
                            scope.launch {
                                val far = abs(offset.value) > widthPx * 0.3f || abs(velocityX) > 1200f
                                if (widgets.size > 1 && far) {
                                    val dir = if (offset.value + velocityX * 0.05f < 0) 1 else -1
                                    offset.animateTo(-dir * widthPx, motion.drag())
                                    vm.widgetSwiped(current)
                                    index = (index + dir + widgets.size) % widgets.size
                                    haptics.detent()
                                    offset.snapTo(dir * widthPx * 0.35f)
                                }
                                offset.animateTo(0f, motion.drag())
                            }
                        }

                        override fun onTap(appWidgetId: Int) = vm.widgetTapped(current).let { }
                    },
                )
                }
            }
            val until = current.pinnedUntil?.takeIf { it > now }
            if (until != null) PinBadge(minutesLeft = ((until - now) / 60_000L + 1).toInt(), Modifier.align(Alignment.TopEnd))

            WidgetMenu(
                w = menuFor,
                pinned = menuFor?.pinnedUntil?.let { it > now } == true,
                why = { vm.widgetWhy(it) },
                onDismiss = { menuFor = null },
                onPin = { w ->
                    haptics.correction()
                    vm.pinWidget(w)
                },
                onUnpin = { w -> vm.unpinWidget(w) },
                onAdd = onAdd,
                onRemove = { w ->
                    haptics.correction()
                    vm.removeWidget(w.id)
                },
            )
        }
        StackDots(widgets.size, index)
    }
}

@Composable
private fun HostedWidget(w: StackWidget, vm: HomeViewModel, widthDp: Float, gestures: WidgetGestures) {
    val activity = LocalContext.current
    // One view per widget id, created with the activity context (widgets inflate with its theme).
    val view = remember(w.id) { vm.widgetHost.createView(activity, w.id, w.info) }
    LaunchedEffect(view, widthDp, w.heightDp) { view.fitTo(widthDp, w.heightDp) }
    AndroidView(
        factory = { view.also { (it.parent as? android.view.ViewGroup)?.removeView(it) } },
        update = { it.gestures = gestures },
        modifier = Modifier.fillMaxWidth().height(w.heightDp.dp),
    )
}

@Composable
private fun PinBadge(minutesLeft: Int, modifier: Modifier) {
    Row(
        modifier
            .offset(x = (-12).dp, y = (-14).dp)
            .height(28.dp)
            .homeGlass(RoundedCornerShape(AugurRadius.radiusFull))
            .padding(horizontal = 10.dp)
            .semantics { contentDescription = "Pinned, $minutesLeft minutes left" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Glyph(AugurGlyphs.pushpin, 14.dp, Augur.colors.homeText)
        Text("Pinned · $minutesLeft min", style = homeTextStyle(Augur.type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600))))
    }
}

@Composable
fun StackDots(count: Int, active: Int) {
    Row(
        Modifier.padding(top = 4.dp).height(AugurSize.stackDotsHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(count) { i ->
            val a by animateFloatAsState(if (i == active) 1f else 0.4f, Augur.motion.snappy(), label = "dot")
            Box(Modifier.size(AugurSize.stackDot).alpha(a).clip(CircleShape).background(Augur.colors.homeText))
        }
    }
}

@Composable
private fun EmptyStack(onAdd: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val shape = RoundedCornerShape(STACK_RADIUS)
    Row(
        Modifier
            .padding(horizontal = AugurSize.gutter)
            .fillMaxWidth()
            .height(96.dp)
            .clip(shape)
            .background(c.homeGlass, shape)
            .drawBehind {
                val r = STACK_RADIUS.toPx()
                drawRoundRect(
                    color = c.homeText.copy(alpha = 0.45f),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .pressable(
                pressedScale = 0.98f,
                onLongClick = {
                    haptics.longPress()
                    onAdd()
                },
                onClick = onAdd,
            )
            .padding(horizontal = AugurSpace.space5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(AugurGlyphs.plus, AugurSize.iconMd, c.homeText)
        Column {
            Text("Add a widget", style = homeTextStyle(Augur.type.bodyStrong.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600))))
            Text("Long-press here. Augur shows the one you need most.", style = Augur.type.footnote, color = c.homeTextSecondary)
        }
    }
}

@Composable
private fun WidgetMenu(
    w: StackWidget?,
    pinned: Boolean,
    why: (StackWidget) -> String,
    onDismiss: () -> Unit,
    onPin: (StackWidget) -> Unit,
    onUnpin: (StackWidget) -> Unit,
    onAdd: () -> Unit,
    onRemove: (StackWidget) -> Unit,
) {
    val c = Augur.colors
    // "Why this?" shows its one line in place of the item (M0 widget menu).
    var showWhy by remember(w?.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
        DropdownMenu(
            expanded = w != null,
            onDismissRequest = onDismiss,
            containerColor = c.overlay,
            shape = RoundedCornerShape(AugurRadius.radiusMd),
            offset = androidx.compose.ui.unit.DpOffset((-16).dp, 0.dp),
        ) {
            if (w == null) return@DropdownMenu
            Text(
                "${w.label} · ${w.appLabel}",
                style = Augur.type.caption,
                color = c.textTertiary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            )
            MenuItem(AugurGlyphs.pushpin, if (pinned) "Unpin" else "Pin for 1 hour") {
                onDismiss()
                if (pinned) onUnpin(w) else onPin(w)
            }
            if (showWhy) {
                Text(
                    why(w),
                    style = Augur.type.footnote,
                    color = c.text,
                    modifier = Modifier.widthIn(max = 260.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else {
                MenuItem(AugurGlyphs.info, "Why this?") { showWhy = true }
            }
            MenuItem(AugurGlyphs.plus, "Add widget") {
                onDismiss()
                onAdd()
            }
            MenuItem(AugurGlyphs.trash, "Remove") {
                onDismiss()
                onRemove(w)
            }
        }
    }
}

@Composable
fun MenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, style = Augur.type.body, color = Augur.colors.text) },
        leadingIcon = { Glyph(icon) },
        onClick = onClick,
        modifier = Modifier.heightIn(min = AugurSize.touchMin).padding(end = 24.dp),
    )
}

// ---------------------------------------------------------------- picker

private data class ProviderGroup(val pkg: String, val appLabel: String, val providers: List<AppWidgetProviderInfo>)

/** "Add a widget": every provider, grouped by app. Android may refuse a bind; the reason shows inline. */
@Composable
fun WidgetPicker(vm: HomeViewModel, refused: String?, onPick: (AppWidgetProviderInfo) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps by vm.apps.collectAsStateWithLifecycle()
    val groups by produceState(emptyList<ProviderGroup>(), apps) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val labels = apps.associate { it.pkg to it.label }
            vm.widgetHost.providers()
                .groupBy { it.provider.packageName }
                .map { (pkg, ps) -> ProviderGroup(pkg, labels[pkg] ?: pkg, ps.sortedBy { it.loadLabel(context.packageManager) }) }
                .sortedBy { it.appLabel.lowercase() }
        }
    }
    val c = Augur.colors
    AugurSheet(onDismiss = onDismiss) {
        Text("Add a widget", style = Augur.type.title2, color = c.text)
        Text("It joins the stack. Swipe the stack to move between widgets.", style = Augur.type.footnote, color = c.textSecondary)
        LazyColumn(
            Modifier.padding(top = AugurSpace.space3).heightIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (g in groups) {
                item(key = "h:" + g.pkg) {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val app = apps.firstOrNull { it.pkg == g.pkg }
                        if (app != null) com.muthukumar.augur.core.design.AppIcon(app.key, 28.dp, null) { vm.icon(app, it) }
                        Text(g.appLabel, style = Augur.type.bodyStrong, color = c.text, modifier = Modifier.weight(1f))
                        Text("${g.providers.size} widget${if (g.providers.size == 1) "" else "s"}", style = Augur.type.caption, color = c.textTertiary)
                    }
                }
                items(g.providers, key = { it.provider.flattenToString() + it.profile.hashCode() }) { p ->
                    ProviderItem(p, refused == p.provider.flattenToString(), onPick)
                }
            }
        }
    }
}

@Composable
private fun ProviderItem(p: AppWidgetProviderInfo, refused: Boolean, onPick: (AppWidgetProviderInfo) -> Unit) {
    val context = LocalContext.current
    val c = Augur.colors
    val density = context.resources.displayMetrics.densityDpi
    val preview by produceState<Drawable?>(null, p) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { p.loadPreviewImage(context, density) ?: p.loadIcon(context, density) }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(AugurRadius.radiusLg)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.canvas, shape)
            .border(1.dp, c.line, shape)
            .padding(12.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(AugurRadius.radiusMd)).background(c.surface),
            contentAlignment = Alignment.Center,
        ) {
            val d = preview
            if (d != null) {
                val bmp = remember(d) {
                    val w = d.intrinsicWidth.takeIf { it > 0 } ?: 256
                    val h = d.intrinsicHeight.takeIf { it > 0 } ?: 256
                    d.toBitmap(w, h).asImageBitmap()
                }
                Image(bmp, null, contentScale = ContentScale.Fit, modifier = Modifier.padding(8.dp))
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.loadLabel(context.packageManager), style = Augur.type.bodyStrong, color = c.text)
                val cw = p.targetCellWidth.takeIf { it > 0 }
                val ch = p.targetCellHeight.takeIf { it > 0 }
                if (cw != null && ch != null) Text("$cw × $ch", style = Augur.type.caption, color = c.textTertiary)
            }
            CardButton("Add", primary = true) { onPick(p) }
        }
        if (refused) {
            Text("Android didn't allow this widget.", style = Augur.type.footnote, color = c.danger, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
