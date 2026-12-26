package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.roundToIntRect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.CaptureTarget
import com.muthukumar.augur.core.context.Tile
import dev.tint.PopupMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The menu of whatever is held, growing out of where it is. An app has a card instead ([GrownCard]). */
@Composable
internal fun HeldMenu(vm: HomeViewModel, held: Held?, hands: HomeHands, actions: HomeActions, onPutAway: (() -> Unit)?) {
    // The last one stays while its menu closes, with the lines it had.
    var shown by remember { mutableStateOf(held) }
    var putAway by remember { mutableStateOf(onPutAway) }
    if (held != null) { shown = held; putAway = onPutAway }
    val it = shown ?: return
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val room = with(density) { window.width.toDp() } - 20.dp
    // Opened from search, there is nothing left on screen to grow out of.
    val at = it.at ?: Rect(Offset(window.width / 2f, window.height * .6f), Size.Zero)
    PopupMenu(
        expanded = held != null, onDismiss = { vm.hold(null) }, anchor = at.roundToIntRect(), alignEnd = false,
        width = min(room, 290.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = with(density) { window.height.toDp() } * .7f).verticalScroll(rememberScrollState()).testTag("menu"),
        ) { Menu(vm, it, hands, actions, putAway) }
    }
}

@Composable
private fun ColumnScope.Menu(vm: HomeViewModel, held: Held, hands: HomeHands, actions: HomeActions, onPutAway: (() -> Unit)?) {
    val now by vm.now.collectAsStateWithLifecycle()
    val layout by vm.layout.collectAsStateWithLifecycle()
    when (held) {
        is Held.App -> Unit // it grows into a card of its own

        is Held.Home -> HomeMenu(
            layout,
            onPutAway = onPutAway?.let { { vm.hold(null); it() } },
            onAway = { vm.hold(Held.Away(held.at)) },
            onPeople = { vm.show(Cover.People) },
            onAddWidget = { vm.show(Cover.Widgets) },
            onShow = { vm.hold(null); vm.change(layout.withHidden(it, false)) },
            onWallpaper = { vm.hold(null); actions.open(Door.WALLPAPER) },
            onLearned = { vm.hold(null); actions.open(Door.LEARNED) },
            onSettings = { vm.hold(null); actions.open(Door.SETTINGS) },
        )

        is Held.Away -> AwayMenu(layout, today = layout.formOn(dayOf(now)), breakAfter = vm.breakAfter.collectAsStateWithLifecycle().value, onChange = vm::change)

        is Held.Person -> PersonMenu(held.friend, onWrite = { vm.hold(null); hands.write(held.friend) }, onChoose = { vm.show(Cover.People) }, onDrop = { vm.hold(null); vm.dropCaller(held.friend.key) })

        is Held.Part -> {
            val tiles by vm.tileSettings.collectAsStateWithLifecycle()
            PartMenu(
                held.zone, layout, quickActions = !tiles.stripOff, onChange = vm::change, onQuickActions = vm::suggestActions, onPeople = { vm.show(Cover.People) },
                onHide = { vm.hold(null); vm.change(layout.withHidden(held.zone, true)) },
            )
        }

        is Held.Widget -> {
            val groups by vm.widgets.groups.collectAsStateWithLifecycle()
            val grid by vm.widgets.grid.collectAsStateWithLifecycle()
            val group = groups.firstOrNull { it.key == held.group } ?: return
            val w = group.members.firstOrNull { it.id == held.id } ?: return
            WidgetMenu(
                group, w, grid ?: return, now, why = vm.widgets.why(w),
                onSize = { x, y -> vm.widgets.resize(group.key, x, y) },
                onPin = { on -> vm.hold(null); vm.widgets.pin(w, on) },
                onUnstack = { vm.hold(null); vm.widgets.unstack(w.id) },
                onSetUp = if (w.info?.canBeSetUpAgain == true) { { vm.hold(null); actions.setUpWidget(w.id) } } else null,
                onAdd = { vm.show(Cover.Widgets) },
                onRemove = { vm.hold(null); vm.widgets.remove(w.id) },
            )
        }

        is Held.Action -> ActionMenu(held.suggestion, onNotNow = { vm.notNow(held.suggestion) }, onNever = { vm.neverSuggest(held.suggestion.tile) })

        is Held.Ask -> when (held.tile) {
            Tile.TIMER -> TimerMenu { minutes ->
                vm.hold(null)
                hands.attempt { actions.start(minutes?.let(vm.tiles::timerIntent) ?: vm.tiles.timerAppIntent()).also { if (!it) vm.say("No clock app on this phone starts timers") } }
            }
            Tile.BRIGHTNESS -> BrightnessMenu(
                remember { vm.tiles.brightness() }, remember { vm.tiles.adaptiveBrightness() }, onLevel = vm.tiles::setBrightness, onAdaptive = vm.tiles::setAdaptive,
            )
            Tile.CAPTURE -> {
                val targets by produceState<List<CaptureTarget>?>(null) { value = withContext(Dispatchers.IO) { vm.tiles.captureTargets() } }
                targets?.let { all ->
                    CaptureMenu(all) { t ->
                        vm.hold(null)
                        vm.setCapture(t.pkg)
                        hands.attempt { actions.start(vm.tiles.captureIntent(t.pkg)) }
                    }
                }
            }
            else -> Unit
        }
    }
}

private val AppWidgetProviderInfo.canBeSetUpAgain get() = configure != null && widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
