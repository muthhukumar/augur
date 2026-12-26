package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.SearchPosition
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.core.design.HomeTheme
import com.muthukumar.augur.core.design.HomeTone
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.feature.search.SearchScreen
import dev.tint.Tint
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Home and what covers it. Home suits the wallpaper ([tone]); search and the pickers are pages, so they follow the system. */
@Composable
fun HomeScreen(vm: HomeViewModel, actions: HomeActions, tone: HomeTone) {
    val cover by vm.cover.collectAsStateWithLifecycle()
    val held by vm.held.collectAsStateWithLifecycle()
    val visit by vm.visit.collectAsStateWithLifecycle()
    val launch = rememberLaunchOptions()
    val haptics = rememberAugurHaptics()
    val drag = remember { DockDrag() }
    var moving by remember { mutableStateOf(false) }
    val hands = remember(vm, actions, launch, haptics) { HomeHands(vm, actions, launch, haptics, drag) { moving = it } }

    // Nothing stays in the hand across a return home.
    LaunchedEffect(visit) { drag.cancel(); moving = false }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L); vm.tick() }
        }
    }

    HomeTheme(tone) {
        val aside = rememberAside(Tint.motion, haptics)
        LaunchedEffect(visit) { aside.reset() }
        HomePage(vm, actions, hands, drag, aside, tone, visit, moving)
        HeldMenu(vm, held.takeIf { it !is Held.App && cover != Cover.Search }, hands, actions, onSeeWallpaper = { aside.settle(small = true) })
    }
    AugurTheme {
        val motion = Tint.motion
        AnimatedVisibility(
            cover == Cover.Search,
            enter = slideInVertically(motion.page()) { it / 5 } + fadeIn(motion.page()),
            exit = slideOutVertically(motion.page()) { it / 5 } + fadeOut(motion.page()),
        ) { SearchScreen(hands.search, open = transition.targetState != EnterExitState.PostExit, covered = held != null) }
        HeldMenu(vm, held.takeIf { it !is Held.App && cover == Cover.Search }, hands, actions, onSeeWallpaper = {})
        HeldApp(vm, held as? Held.App, hands)
        WidgetPicker(vm, visible = cover == Cover.Widgets, onAdd = actions::addWidget, onClose = { vm.show(Cover.None) })
        DockAppPicker(vm, slot = (cover as? Cover.DockApp)?.slot, onClose = { vm.show(Cover.None) })
    }
}

@Composable
private fun HomePage(vm: HomeViewModel, actions: HomeActions, hands: HomeHands, drag: DockDrag, aside: Aside, tone: HomeTone, visit: Int, moving: Boolean) {
    val layout by vm.layout.collectAsStateWithLifecycle()
    val ranked by vm.row.collectAsStateWithLifecycle()
    val row = remember(ranked, layout.rowSlots) { ranked?.fitted(layout.rowSlots) }
    val dock by vm.dock.collectAsStateWithLifecycle()
    val waiting by vm.waiting.collectAsStateWithLifecycle()
    val things by vm.things.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val groups by vm.widgets.groups.collectAsStateWithLifecycle()
    val grid by vm.widgets.grid.collectAsStateWithLifecycle()
    val tileStates by vm.tileStates.collectAsStateWithLifecycle()
    val tiles by vm.tileSettings.collectAsStateWithLifecycle()
    val limits by vm.limits.collectAsStateWithLifecycle()
    val justLeft by vm.justLeft.collectAsStateWithLifecycle()
    val waiters by vm.waiters.collectAsStateWithLifecycle()
    val cameHome = remember(visit) { now }
    val counts: (String) -> Int = { waiting[it]?.size ?: 0 }
    val facts: (RowEntry) -> TileFacts = { e ->
        // Only an app he had left for a while when he came home: the one he came from isn't news.
        val left = justLeft[e.app.pkg]?.takeIf { cameHome - it >= MINUTE_MS }
        TileFacts(limits[e.app.pkg], left?.let { ((now - it) / MINUTE_MS).toInt() }, counts(e.app.pkg))
    }

    val density = LocalDensity.current
    val measured = remember { HomeMeasure() }
    val screenWidth = LocalWindowInfo.current.containerSize.width
    LaunchedEffect(measured.gridWidth, measured.gridRoom, screenWidth) {
        if (measured.gridWidth > 0) with(density) { vm.widgets.measured(measured.gridWidth.toDp().value, screenWidth.toDp().value, measured.gridRoom.toDp().value) }
    }
    // The wallpaper draws its picture in the free band, once things have settled.
    LaunchedEffect(measured.freeTop, measured.freeBottom, moving) {
        if (moving) return@LaunchedEffect
        delay(300)
        actions.wallpaperSpace(measured.freeTop, measured.freeBottom)
    }

    Box(
        Modifier.fillMaxSize()
            .pointerInput(vm) {
                awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) vm.onTouch() }
            }
            .shade(tone) { 1f - aside.progress }
            .pinchedAside(aside, onStart = { vm.hold(null) })
            .swipes(onUp = hands::search, onDown = actions::showNotifications)
            .emptyTaps(doubleTap = !tiles.doubleTapOff, onDoubleTap = vm::lock, onHold = { vm.hold(Held.Home(Rect(it, Size.Zero))) })
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Search") { hands.search(); true },
                    CustomAccessibilityAction("Home menu") { vm.hold(Held.Home(null)); true },
                )
            }
            .testTag("home"),
    ) {
        HomeStack(
            zones = layout.visible, searchOnTop = layout.search == SearchPosition.TOP, top = WindowInsets.statusBars.getTop(density) + with(density) { 6.dp.roundToPx() },
            moving, measured, Modifier.graphicsLayer { with(aside) { shrink() } }.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            people = { People(waiters, now, hands) },
            now = { NowStack(things, room = with(density) { measured.free.toDp() }, hands) },
        ) { zone ->
            when (zone) {
                HomeZone.WIDGETS -> grid?.let { WidgetGridZone(vm.widgets, vm.widgetHost::createView, groups, it, visit, hands) }
                HomeZone.ROW -> Gaps(zone, hands) {
                    Suggestions(row, layout, facts, drag.item, canCarry = layout.dockSlots > 0, hands)
                }
                HomeZone.DOCK -> Gaps(zone, hands) { Dock(dock, layout.dockLabels, counts, drag, hands) }
                HomeZone.SEARCH -> SearchBar(if (tiles.stripOff) emptyList() else row?.tiles.orEmpty(), tileStates, hands)
            }
        }
        // While home is small, a touch anywhere brings it back.
        if (aside.isSmall) Box(
            Modifier.fillMaxSize().pointerInput(aside) { awaitEachGesture { awaitFirstDown().consume(); aside.settle(small = false) } }
                .semantics { contentDescription = "Home is out of the way"; onClick("Bring it back") { aside.settle(small = false); true } }.testTag("aside"),
        )
        drag.item?.let { carried ->
            val size = 58.dp
            val half = with(density) { size.toPx() / 2 }
            // Held a little above the finger, so it can be seen.
            Box(
                Modifier.offset { IntOffset((drag.pointer.x - half).roundToInt(), (drag.pointer.y - half * 2.2f).roundToInt()) }
                    .graphicsLayer { scaleX = 1.08f; scaleY = 1.08f },
            ) {
                val entry = carried.entry
                if (entry != null) EntryIcon(entry, size, hands) else AppIcon(carried.app.key, size) { hands.icon(carried.app, it) }
            }
        }
    }
}

private const val MINUTE_MS = 60_000L

/** The card of the app he holds, on home or in search. */
@Composable
private fun HeldApp(vm: HomeViewModel, held: Held.App?, hands: HomeHands) {
    val now by vm.now.collectAsStateWithLifecycle()
    val waiting by vm.waiting.collectAsStateWithLifecycle()
    val limits by vm.limits.collectAsStateWithLifecycle()
    val row by vm.row.collectAsStateWithLifecycle()
    GrownCard(held, ground = { cardGround(it.app, hands) }, onDismiss = { vm.hold(null) }) {
        HoldCard(it, limits[it.app.pkg], waiting[it.app.pkg].orEmpty(), now, row?.placeName, placeKnown = row?.ctx?.placeId != null, cardGround(it.app, hands), touch = hands, does = hands)
    }
}

/** The space between a part's apps belongs to it: holding it opens its menu, and a tap that just missed an icon does nothing. */
@Composable
private fun Gaps(zone: HomeZone, hands: HomeHands, content: @Composable () -> Unit) {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    Box(
        bounds.modifier.pointerInput(zone) { detectTapGestures(onLongPress = { haptics.longPress(); hands.hold(Held.Part(zone, bounds.value)) }) }
            .semantics { customActions = listOf(CustomAccessibilityAction("Change the ${zone.title.lowercase()}") { hands.hold(Held.Part(zone, bounds.value)); true }) },
        propagateMinConstraints = true,
    ) { content() }
}

/** The wallpaper darkens (or lightens) behind home's lower half, as much as its colours need. */
@Composable
private fun Modifier.shade(tone: HomeTone, strength: () -> Float): Modifier {
    val color = (if (tone.lightText) Color.Black else Color.White).copy(alpha = tone.scrimAlpha)
    return drawBehind {
        val top = size.height * .5f
        drawRect(Brush.verticalGradient(0f to Color.Transparent, .45f to color, 1f to color, startY = top, endY = size.height), Offset(0f, top), alpha = strength())
    }
}

/** A swipe up or down anywhere acts as soon as it is far enough, once. */
@Composable
private fun Modifier.swipes(onUp: () -> Unit, onDown: () -> Unit): Modifier {
    val up by rememberUpdatedState(onUp)
    val down by rememberUpdatedState(onDown)
    return pointerInput(Unit) {
        val far = 44.dp.toPx()
        var moved = 0f
        var done = false
        detectVerticalDragGestures(onDragStart = { moved = 0f; done = false }) { change, dy ->
            change.consume()
            moved += dy
            if (!done && moved < -far) { done = true; up() }
            if (!done && moved > far) { done = true; down() }
        }
    }
}

/** Touches on the bare wallpaper. [onHold] says where. */
@Composable
internal fun Modifier.emptyTaps(doubleTap: Boolean, onDoubleTap: () -> Unit, onHold: (Offset) -> Unit): Modifier {
    val haptics = rememberAugurHaptics()
    val double by rememberUpdatedState(onDoubleTap)
    val hold by rememberUpdatedState(onHold)
    return pointerInput(doubleTap) {
        detectTapGestures(onDoubleTap = if (doubleTap) { _ -> double() } else null, onLongPress = { haptics.longPress(); hold(it) })
    }
}
