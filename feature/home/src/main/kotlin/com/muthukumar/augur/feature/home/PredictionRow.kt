package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.SheetRow
import com.muthukumar.augur.core.design.homeGlass
import com.muthukumar.augur.core.design.homeTextStyle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.launch

/** What the row needs from home: icons, and what a tap or long-press does. */
interface RowActions {
    suspend fun appIcon(app: AppEntry, px: Int): android.graphics.Bitmap?
    suspend fun entryIcon(e: RowEntry, px: Int): android.graphics.Bitmap?
    fun open(e: RowEntry, bounds: androidx.compose.ui.geometry.Rect?)
    fun menu(e: RowEntry)
}

/**
 * The prediction row (spec: 4 slots, 56 dp icons + 12 sp label; tap = launch; long-press = action
 * sheet; horizontal swipe = ranks 5–8). Empty slots stay empty and keep their places. A slot whose
 * app changed cross-fades over 150 ms; a slot whose app stayed doesn't animate. [visit] changes on
 * every return home and brings the row back to its first page.
 */
@Composable
fun PredictionRow(row: LiveRow?, visit: Int, actions: RowActions, modifier: Modifier = Modifier) {
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(visit) { if (pager.currentPage != 0) pager.scrollToPage(0) }
    val slots = row?.slots ?: List(4) { null }
    val more = row?.more.orEmpty()
    val count = slots.count { it != null }
    val motion = Augur.motion
    Box(
        modifier
            .padding(horizontal = AugurSize.gutter)
            .fillMaxWidth()
            .height(AugurSize.rowTrayHeight)
            .homeGlass(RoundedCornerShape(AugurRadius.radiusXl))
            .semantics { contentDescription = if (count == 0) "Suggested apps. None right now." else "Suggested apps, $count" }
            .testTag("row"),
    ) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { it }) { page ->
            val items = if (page == 0) slots else List(4) { more.getOrNull(it) }
            Row(Modifier.fillMaxSize().padding(top = 12.dp)) {
                items.forEachIndexed { i, e ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        AnimatedContent(
                            targetState = e,
                            contentKey = { it?.key },
                            transitionSpec = { fadeIn(motion.slotCrossfade()) togetherWith fadeOut(motion.slotCrossfade()) },
                            label = "slot${page * 4 + i + 1}",
                        ) { entry ->
                            if (entry != null) RowSlot(entry, actions)
                            else Spacer(Modifier.width(AugurSize.rowIcon).height(AugurSize.rowIcon + 20.dp))
                        }
                    }
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 96.dp).height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(2) { i ->
                val a by animateFloatAsState(if (pager.currentPage == i) 1f else 0.4f, Augur.motion.snappy(), label = "page$i")
                Box(
                    Modifier.size(AugurSize.stackDot).alpha(a).clip(CircleShape).background(Augur.colors.homeText)
                        .pressable { scope.launch { pager.animateScrollToPage(i) } },
                )
            }
        }
    }
}

@Composable
private fun RowSlot(e: RowEntry, actions: RowActions) {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    Column(
        Modifier
            .width(90.dp)
            .trackBounds(bounds)
            .pressable(onLongClick = {
                haptics.longPress()
                actions.menu(e)
            }) { actions.open(e, bounds.value) }
            .semantics { contentDescription = "${e.label}, suggested, slot ${e.slot}" }
            .testTag("slot:${e.key}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PredictedIcon(e, AugurSize.rowIcon, actions)
        Text(
            e.label,
            style = homeTextStyle(Augur.type.caption),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** An app icon, or a shortcut's icon with its app as a badge (spec: "badge with the app icon"). */
@Composable
fun PredictedIcon(e: RowEntry, size: Dp, actions: RowActions) {
    Box(Modifier.size(size)) {
        AppIcon(e.key, size, null) { actions.entryIcon(e, it) }
        if (e.shortcut != null) {
            val badge = AugurSize.badge * (size / AugurSize.rowIcon)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(3.dp, 3.dp)
                    .size(badge + 4.dp)
                    .clip(CircleShape)
                    .background(Augur.colors.surface),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(e.app.key, badge, null) { actions.appIcon(e.app, it) }
            }
        }
    }
}

/**
 * Long-press on a predicted app (M0 "Prediction action sheet"): the one-line "Why this?", then
 * Not now, Never here, Pin to dock and App info. Corrections apply at once with the CONFIRM haptic.
 */
@Composable
fun ActionSheet(
    e: RowEntry,
    placeName: String?,
    placeKnown: Boolean,
    dockFull: Boolean,
    actions: RowActions,
    onNotNow: () -> Unit,
    onNeverHere: () -> Unit,
    onPin: () -> Unit,
    onAppInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    AugurSheet(onDismiss = onDismiss) {
        Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PredictedIcon(e, 44.dp, actions)
            Column {
                Text(e.label, style = Augur.type.title3, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val where = if (e.slot in 1..4) "slot ${e.slot} of 4" else "rank ${e.slot}"
                Text(if (e.shortcut != null) "Shortcut · ${e.app.label} · $where" else "Suggested · $where", style = Augur.type.footnote, color = c.textSecondary)
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.accentSoft).padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("why"),
        ) {
            Text("WHY THIS?", style = Augur.type.overline, color = c.textSecondary)
            Text(e.why ?: "You open it often, and opened it recently", style = Augur.type.callout, color = c.text, modifier = Modifier.padding(top = 4.dp))
        }
        Box(Modifier.padding(vertical = AugurSpace.space2).fillMaxWidth().height(1.dp).background(c.line))
        SheetRow(AugurGlyphs.eyeOff, "Not now", "Hide for 2 hours in this context", onClick = {
            haptics.correction()
            onNotNow()
        })
        if (placeKnown) {
            SheetRow(AugurGlyphs.pinOff, "Never here", "Never suggest at ${placeName ?: "this place"}", onClick = {
                haptics.correction()
                onNeverHere()
            })
        } else {
            SheetRow(AugurGlyphs.pinOff, "Never here", "Place not known yet", titleColor = c.textDisabled, onClick = { haptics.reject() })
        }
        SheetRow(AugurGlyphs.dock, "Pin to dock", if (dockFull) "Dock is full: pick one to replace" else "Keep it one tap away", onClick = {
            if (!dockFull) haptics.correction()
            onPin()
        })
        SheetRow(AugurGlyphs.appInfo, "App info", onClick = onAppInfo)
    }
}

/** "Pin to dock" with a full dock: tap the dock app to swap out. */
@Composable
fun DockReplaceSheet(app: AppEntry, dock: List<AppEntry?>, actions: RowActions, onPick: (slot: Int) -> Unit, onDismiss: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    AugurSheet(onDismiss = onDismiss) {
        Text("Replace a dock app", style = Augur.type.title2, color = c.text)
        Text("${app.label} takes its place. The dock never changes on its own.", style = Augur.type.footnote, color = c.textSecondary)
        Row(Modifier.padding(top = AugurSpace.space4, bottom = AugurSpace.space2).fillMaxWidth()) {
            dock.forEachIndexed { slot, d ->
                Column(
                    Modifier.weight(1f).pressable {
                        haptics.correction()
                        onPick(slot)
                    }.semantics { contentDescription = "Replace ${d?.label ?: "empty slot ${slot + 1}"}" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (d != null) AppIcon(d.key, 48.dp, null) { actions.appIcon(d, it) }
                    else Box(Modifier.size(48.dp).clip(CircleShape).background(c.accentSoft))
                    Text(
                        d?.label ?: "Empty",
                        style = Augur.type.caption.copy(fontWeight = FontWeight(400)),
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
