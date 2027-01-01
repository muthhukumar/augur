package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.SearchPosition
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.core.design.HomeTheme
import com.muthukumar.augur.core.design.HomeTone
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.feature.search.SearchScreen
import com.muthukumar.augur.feature.search.warmSearch
import dev.tint.Tint
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** How long home is there before it loads what search will need. */
private const val AT_REST_MS = 1500L

/** What lies over the wallpaper behind search: his picture stays, and words on it can be read. */
private val VEIL = Color(0xFF020806).copy(alpha = .83f)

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

    val arrival = remember { Arrival() }
    remember(visit) { arrival.mark() }
    // Nothing stays in the hand across a return home.
    LaunchedEffect(visit) { drag.cancel(); moving = false }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L); vm.tick() }
        }
    }

    val density = LocalDensity.current
    LaunchedEffect(hands, density) { delay(AT_REST_MS); warmSearch(hands.search, density) }

    HomeTheme(tone) {
        val layout by vm.layout.collectAsStateWithLifecycle()
        val now by vm.now.collectAsStateWithLifecycle()
        val aside = rememberAside(haptics, layout.formOn(dayOf(now)), layout.putAway, onChange = vm::putAway)
        // His wish: it starts put away and a tap opens it. Then it stays open, whatever he does, until he has left the phone
        // alone for a while: it goes back in the dark, before he sees it.
        val starts by rememberUpdatedState(layout.startsAway)
        LaunchedEffect(aside) { vm.longBreaks.collect { if (starts) aside.rest() } }
        // Search stands on the wallpaper itself, so home makes room for it.
        val here by animateFloatAsState(if (cover == Cover.Search) 0f else 1f, Tint.motion.page(), label = "here")
        val covered by remember { derivedStateOf { here == 0f } }
        val shown by remember { derivedStateOf { here == 1f } }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = here }) {
            CompositionLocalProvider(LocalAside provides aside, LocalArrival provides arrival) { HomePage(vm, actions, hands, drag, aside, layout, tone, visit, moving, covered, shown) }
        }
        HeldMenu(vm, held.takeIf { it !is Held.App && cover != Cover.Search }, hands, actions, onPutAway = { aside.settle(away = true) }.takeIf { !aside.isAway })
    }
    AugurTheme {
        val motion = Tint.motion
        val veil = animateFloatAsState(if (cover == Cover.Search) 1f else 0f, motion.page(), label = "veil")
        val dim = Tint.colors.let { if (it.isDark) VEIL else it.bg.copy(alpha = .9f) }
        Box(Modifier.fillMaxSize().drawBehind { if (veil.value > 0f) drawRect(dim, alpha = veil.value) })
        AnimatedVisibility(
            cover == Cover.Search,
            enter = slideInVertically(motion.page()) { it / 5 } + fadeIn(motion.page()),
            exit = slideOutVertically(motion.page()) { it / 5 } + fadeOut(motion.page()),
        ) { SearchScreen(hands.search, open = transition.targetState != EnterExitState.PostExit, covered = held != null) }
        HeldMenu(vm, held.takeIf { it !is Held.App && cover == Cover.Search }, hands, actions, onPutAway = null)
        HeldApp(vm, held as? Held.App, hands)
        WidgetPicker(vm, visible = cover == Cover.Widgets, onAdd = actions::addWidget, onClose = { vm.show(Cover.None) })
        DockAppPicker(vm, slot = (cover as? Cover.DockApp)?.slot, onClose = { vm.show(Cover.None) })
        PeoplePicker(visible = cover == Cover.People, hands.peopleToChoose, onClose = { vm.show(Cover.None) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomePage(vm: HomeViewModel, actions: HomeActions, hands: HomeHands, drag: DockDrag, aside: Aside, layout: HomeLayout, tone: HomeTone, visit: Int, moving: Boolean, covered: Boolean, shown: Boolean) {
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
    val brain by vm.brain.collectAsStateWithLifecycle()
    val waiters by vm.waiters.collectAsStateWithLifecycle()
    val callers by vm.callers.collectAsStateWithLifecycle()
    val news: (String) -> AppNews = { AppNews(limits[it], waiting[it]?.size ?: 0) }
    val lit = remember(row, dock) { row?.lit(dock.mapNotNull { it?.pkg }).orEmpty() }

    val density = LocalDensity.current
    val haptics = rememberAugurHaptics()
    val measured = remember { HomeMeasure() }
    val screen = LocalWindowInfo.current.containerSize
    val screenWidth = screen.width
    LaunchedEffect(measured.gridWidth, measured.gridRoom, screenWidth) {
        if (measured.gridWidth > 0) with(density) { vm.widgets.measured(measured.gridWidth.toDp().value, screenWidth.toDp().value, measured.gridRoom.toDp().value) }
    }
    // Where the bars are, shown or not: the lock screen hides them, and home would shift when they come back after an unlock.
    val statusBar = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val navigationBar = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
    LaunchedEffect(aside, screen, navigationBar) { aside.place = with(density) { Offset(screen.width - 62.dp.toPx(), screen.height - navigationBar - 66.dp.toPx()) } }
    // The wallpaper draws its picture in the free band, once things have settled: all of the screen while home is put away.
    LaunchedEffect(measured.freeTop, measured.freeBottom, moving, aside.isAway) {
        if (moving) return@LaunchedEffect
        delay(300)
        if (aside.isAway) actions.wallpaperSpace(statusBar, screen.height) else actions.wallpaperSpace(measured.freeTop, measured.freeBottom)
    }

    val shielded = !shown || !aside.isWhole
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
                if (!shielded) customActions = listOf(
                    CustomAccessibilityAction("Search") { hands.search(); true },
                    CustomAccessibilityAction("Home menu") { vm.hold(Held.Home(null)); true },
                )
            }
            .testTag("home"),
    ) {
        // What fills the disc of an app with a daily limit, or of one that is being installed, moves while he can see it.
        val filling = limits.values.any { it.part > 0f && it.part < 1f } || things.any { it is Now.Arriving }
        val water = rememberWater(on = (filling || brain != null) && !aside.isGone && !covered, visit)
        val tank = rememberTank(brain, water)
        CompositionLocalProvider(LocalWater provides water) { HomeStack(
            zones = layout.visible, searchOnTop = layout.search == SearchPosition.TOP, top = statusBar + with(density) { 6.dp.roundToPx() },
            moving, measured, Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility).padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .homeHidden(shielded), gone = { aside.isGone || covered },
            tank,
            people = { People(waiters, now, hands) },
            now = { NowStack(things, room = with(density) { measured.free.toDp() }, hands) { measured.lineRests = it } },
        ) { zone ->
            when (zone) {
                HomeZone.WIDGETS -> grid?.let { WidgetGridZone(vm.widgets, vm.widgetHost::createView, groups, it, visit, hands) }
                HomeZone.PEOPLE -> if (callers.isNotEmpty()) Gaps(zone, hands) { CallRow(callers, hands) }
                HomeZone.ROW -> Gaps(zone, hands) {
                    Suggestions(row, layout, lit, news, drag.item, canCarry = layout.dockSlots > 0, hands)
                }
                HomeZone.DOCK -> Gaps(zone, hands) { Dock(dock, lit, news, drag, hands) }
                HomeZone.SEARCH -> SearchBar(if (tiles.stripOff) emptyList() else row?.tiles.orEmpty(), tileStates, hands, alone = layout.search == SearchPosition.TOP)
            }
        } }
        HomeShield(active = shielded)
        // Who wrote, and who to call: it lights up for them, and TalkBack says who.
        val called = remember(waiters, callers) { buildSet { waiters.forEach { add("${it.name} is waiting") }; callers.forEach { if (it.missedTs != null) add("${it.friend.name} called") else if (it.due) add("${it.friend.name}, about when you usually talk") } } }
        if (!covered) PutAway(aside, called, onOpen = { haptics.confirm(); aside.settle(away = false) }, onHold = { vm.hold(Held.Away(it)) })
        drag.item?.let { carried ->
            val size = 58.dp
            val half = with(density) { size.toPx() / 2 }
            // Held a little above the finger, so it can be seen.
            Box(
                Modifier.offset { IntOffset((drag.pointer.x - half).roundToInt(), (drag.pointer.y - half * 2.2f).roundToInt()) }
                    .graphicsLayer { scaleX = 1.08f; scaleY = 1.08f },
            ) {
                AppDisc(carried.app, carried.entry, lit = true, limit = null, waiting = false, hands, size = size)
            }
        }
    }
}

/** Hides home's parts from TalkBack while they are not all there, so a hidden app can't be invoked through its semantics either. */
internal fun Modifier.homeHidden(active: Boolean): Modifier = if (active) clearAndSetSemantics { } else this

/** Takes every pointer while home is not all there, so nothing hidden or still moving can be opened; what is above it (the bubble) and what is behind it (home's own swipes and holds) still get their gestures. */
@Composable
internal fun BoxScope.HomeShield(active: Boolean) {
    if (!active) return
    Box(Modifier.matchParentSize().testTag("homeShield").pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent() }
    })
}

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

/** The day [now] is on, counted from 1970, where he is. */
internal fun dayOf(now: Long): Long = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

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
