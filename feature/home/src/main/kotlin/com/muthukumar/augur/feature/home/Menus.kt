package com.muthukumar.augur.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.CaptureTarget
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.context.TileSuggestion
import com.muthukumar.augur.core.data.AwayForm
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.SearchPosition
import com.muthukumar.augur.core.data.SpanLimits
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Chip
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.MenuChoice
import dev.tint.MenuDivider
import dev.tint.MenuItem
import dev.tint.Switch
import dev.tint.Text
import dev.tint.ThinSlider
import dev.tint.Tint
import dev.tint.pressable

/** What a menu is about, at its top. */
@Composable
internal fun MenuTitle(title: String, detail: String? = null) {
    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 6.dp)) {
        Text(title, style = Tint.type.rowStrong, color = Tint.colors.ink)
        if (detail != null) Text(detail, style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The wallpaper was held: what can be added, what is hidden, and where to go for the rest. */
@Composable
internal fun ColumnScope.HomeMenu(
    layout: HomeLayout, onPutAway: (() -> Unit)?, onAway: () -> Unit, onPeople: () -> Unit, onAddWidget: () -> Unit, onShow: (HomeZone) -> Unit, onWallpaper: () -> Unit, onLearned: () -> Unit, onSettings: () -> Unit,
) {
    MenuTitle("Home", "Hold a part of home to change it")
    if (onPutAway != null) MenuItem("Put home away", Icons.EyeOff, trailing = "Or pinch", onClick = onPutAway)
    MenuItem("Put away as", (layout.awayForm ?: AwayForm.BUBBLE).icon, trailing = layout.awayForm?.title ?: "Changes daily", onClick = onAway)
    MenuItem("Add a widget", Icons.Plus, onClick = onAddWidget)
    MenuItem("People you call", AugurIcons.Call, onClick = onPeople)
    for (z in HomeZone.entries.filter(layout::isHidden)) MenuItem("Show the ${z.title.lowercase()}", Icons.Eye) { onShow(z) }
    MenuItem("Change the wallpaper", AugurIcons.Image, onClick = onWallpaper)
    MenuDivider()
    MenuItem("What Augur learned", Icons.Spark, onClick = onLearned)
    MenuItem("Settings", AugurIcons.Gear, onClick = onSettings)
}

/** What home is once it is put away. When it is, the change shows behind the menu at once. [breakAfter] is how long he leaves the phone alone before home starts anew. */
@Composable
internal fun ColumnScope.AwayMenu(layout: HomeLayout, today: AwayForm, breakAfter: Long, onChange: (HomeLayout) -> Unit) {
    MenuTitle("When home is put away", "A tap opens it, holding it opens this")
    for (form in AwayForm.entries) MenuItem(form.title, form.icon, trailing = if (form == today) "Now" else null) { onChange(layout.copy(awayForm = form)) }
    MenuDivider()
    Toggle("Another one every day", layout.awayForm == null) { onChange(layout.copy(awayForm = if (it) null else today)) }
    Toggle("Always start put away", layout.startsAway, "Again once the phone was locked for ${breakAfter / 60_000} min") { onChange(layout.copy(startsAway = it)) }
}

private val AwayForm.icon get() = when (this) { AwayForm.BUBBLE -> AugurIcons.Bubble; AwayForm.HOLE -> AugurIcons.Hole; AwayForm.CAT -> AugurIcons.Cat }

/** A part of home was held. Changes show behind the menu as they are made. */
@Composable
internal fun ColumnScope.PartMenu(
    zone: HomeZone, layout: HomeLayout, quickActions: Boolean, onChange: (HomeLayout) -> Unit, onQuickActions: (Boolean) -> Unit, onPeople: () -> Unit, onHide: () -> Unit,
) {
    MenuTitle(zone.title, when (zone) {
        HomeZone.ROW -> "In colour: the ones you probably want now"
        HomeZone.DOCK -> "It never changes on its own"
        HomeZone.PEOPLE -> "Whoever you usually talk to about now opens up"
        else -> null
    })
    when (zone) {
        HomeZone.ROW -> {
            MenuChoice("Apps", (1..HomeLayout.MAX_LINES).map { "${layout.copy(rowLines = it).rowSlots}" }, layout.rowLines - 1) { onChange(layout.copy(rowLines = it + 1)) }
        }
        HomeZone.DOCK -> Steps("Apps", layout.dockSlots, 1..HomeLayout.MAX_DOCK) { onChange(layout.copy(dockSlots = it)) }
        HomeZone.PEOPLE -> MenuItem("Choose people", Icons.Check, onClick = onPeople)
        HomeZone.SEARCH -> {
            Toggle("Actions you may want", quickActions, onChange = onQuickActions)
            val top = layout.search == SearchPosition.TOP
            MenuItem(if (top) "Move to the bottom" else "Move to the top of the screen", if (top) AugurIcons.Down else AugurIcons.Up) {
                onChange(layout.copy(search = if (top) SearchPosition.BOTTOM else SearchPosition.TOP))
            }
        }
        HomeZone.WIDGETS -> Unit
    }
    if (layout.canMove(zone, up = true)) MenuItem("Move up", AugurIcons.Up) { onChange(layout.moved(zone, up = true)) }
    if (layout.canMove(zone, up = false)) MenuItem("Move down", AugurIcons.Down) { onChange(layout.moved(zone, up = false)) }
    MenuItem("Hide", Icons.EyeOff, trailing = if (zone == HomeZone.SEARCH) "Swipe up opens it" else null, onClick = onHide)
}

/** One of the people he calls was held. */
@Composable
internal fun ColumnScope.PersonMenu(friend: Friend, onWrite: () -> Unit, onChoose: () -> Unit, onDrop: () -> Unit) {
    MenuTitle(friend.name, "A tap calls")
    MenuItem("Write a message", Icons.Chat, onClick = onWrite)
    MenuItem("Choose people", Icons.Check, onClick = onChoose)
    MenuItem("Take out", Icons.Close, onClick = onDrop)
}

/** A widget was held: its size, its place in a stack, and the way out. */
@Composable
internal fun ColumnScope.WidgetMenu(
    group: WidgetGroup, w: HomeWidget, grid: GridSpec, now: Long, why: String,
    onSize: (Int, Int) -> Unit, onPin: (Boolean) -> Unit, onUnstack: () -> Unit, onSetUp: (() -> Unit)?, onAdd: () -> Unit, onRemove: () -> Unit,
) {
    MenuTitle(w.label, if (group.isStack) why else "Hold and drag to move it")
    val l = group.limits
    if (l.minX < l.maxX || l.minY < l.maxY) SizeGrid(group.cell.spanX, group.cell.spanY, l, grid, onSize)
    if (group.isStack) {
        val pinned = (w.pinnedUntil ?: 0) > now
        MenuItem(if (pinned) "Let the stack choose" else "Keep in front for an hour", Icons.Pin) { onPin(!pinned) }
        MenuItem("Take out of the stack", Icons.Layers, onClick = onUnstack)
    }
    if (onSetUp != null) MenuItem("Set up", Icons.Sliders, onClick = onSetUp)
    MenuItem("Add a widget", Icons.Plus, onClick = onAdd)
    MenuItem("Remove", Icons.Trash, danger = true, onClick = onRemove)
}

/** The grid in small: touch the cell the widget should reach to. Cells it can't reach are only outlined. */
@Composable
private fun SizeGrid(spanX: Int, spanY: Int, limits: SpanLimits, grid: GridSpec, onSize: (Int, Int) -> Unit) {
    val c = Tint.colors
    val haptics = rememberAugurHaptics()
    val rows = minOf(grid.maxRows, limits.maxY.coerceAtLeast(spanY), 6)
    var size by remember(spanX, spanY) { mutableStateOf(spanX to spanY) }
    val pick by rememberUpdatedState(onSize)
    fun at(p: Offset, cellPx: Float) {
        val next = limits.clampX((p.x / cellPx).toInt() + 1).coerceAtMost(grid.cols) to limits.clampY((p.y / cellPx).toInt() + 1).coerceAtMost(rows)
        if (next != size) { size = next; haptics.tick() }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Size", style = Tint.type.row, color = c.ink)
            Text("${size.first} × ${size.second}", style = Tint.type.caption, color = c.ink2)
        }
        Column(
            Modifier
                .pointerInput(limits, rows) { detectTapGestures { at(it, CELL.toPx()); pick(size.first, size.second) } }
                .pointerInput(limits, rows) { detectDragGestures(onDragEnd = { pick(size.first, size.second) }) { change, _ -> change.consume(); at(change.position, CELL.toPx()) } }
                .semantics { contentDescription = "Size, ${size.first} by ${size.second}" }.testTag("sizeGrid"),
        ) {
            for (y in 0 until rows) Row {
                for (x in 0 until grid.cols) {
                    val on = x < size.first && y < size.second
                    val can = x < limits.maxX && y < limits.maxY
                    val shape = RoundedCornerShape(5.dp)
                    Box(Modifier.size(CELL).padding(2.dp).clip(shape).background(if (on) c.accent else if (can) c.surface3 else c.elevated).border(1.dp, c.line, shape))
                }
            }
        }
    }
}

private val CELL = 25.dp

/** An action in the search bar was held: why it is there, and how to be rid of it. */
@Composable
internal fun ColumnScope.ActionMenu(s: TileSuggestion, onNotNow: () -> Unit, onNever: () -> Unit) {
    MenuTitle(s.tile.label, s.why ?: "Suggested for this time of day")
    MenuItem("Not now", Icons.EyeOff, onClick = onNotNow)
    MenuItem("Don't suggest it again", Icons.Close, onClick = onNever)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.TimerMenu(onStart: (minutes: Int?) -> Unit) {
    MenuTitle("Start a timer")
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for (m in listOf(1, 3, 5, 10, 15, 25, 30, 60)) Chip(if (m == 60) "1 h" else "$m min", selected = false, onClick = { onStart(m) })
    }
    MenuItem("Another length", AugurIcons.Timer) { onStart(null) }
}

/** [level] is 0 to 1. Moving the slider turns adaptive brightness off, as Android does. */
@Composable
internal fun ColumnScope.BrightnessMenu(level: Float, adaptive: Boolean, onLevel: (Float) -> Unit, onAdaptive: (Boolean) -> Unit) {
    var now by remember { mutableFloatStateOf(level) }
    var auto by remember { mutableStateOf(adaptive) }
    MenuTitle("Brightness", "${(now * 100).toInt()}%")
    ThinSlider(now, { now = it; auto = false; onLevel(it) }, 0f..1f, Modifier.padding(horizontal = 18.dp, vertical = 6.dp), step = .01f, label = "Brightness")
    Toggle("Adapt to the light", auto) { auto = it; onAdaptive(it) }
}

@Composable
internal fun ColumnScope.CaptureMenu(targets: List<CaptureTarget>, onPick: (CaptureTarget) -> Unit) {
    MenuTitle("Write notes in", if (targets.isEmpty()) "No app on this phone takes text" else "Settings changes it later")
    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) { for (t in targets) MenuItem(t.label, Icons.Note) { onPick(t) } }
}

@Composable
private fun Toggle(label: String, on: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).pressable(scale = .97f, role = Role.Switch) { onChange(!on) }.padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(top = 6.dp, end = 10.dp, bottom = 6.dp)) {
            Text(label, style = Tint.type.row, color = Tint.colors.ink)
            if (detail != null) Text(detail, style = Tint.type.caption, color = Tint.colors.ink2)
        }
        Switch(on, onChange, label = label)
    }
}

@Composable
private fun Steps(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val haptics = rememberAugurHaptics()
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Tint.type.row, color = Tint.colors.ink, modifier = Modifier.weight(1f))
        IconButton(Icons.Minus, "One less", { haptics.tick(); onChange(value - 1) }, size = 40.dp, enabled = value > range.first)
        Text("$value", style = Tint.type.rowStrong, color = Tint.colors.ink, modifier = Modifier.padding(horizontal = 4.dp))
        IconButton(Icons.Plus, "One more", { haptics.tick(); onChange(value + 1) }, size = 40.dp, enabled = value < range.last)
    }
}
