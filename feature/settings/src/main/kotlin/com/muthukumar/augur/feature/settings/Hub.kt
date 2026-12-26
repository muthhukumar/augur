package com.muthukumar.augur.feature.settings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.CaptureTarget
import com.muthukumar.augur.core.context.LockMethod
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Card
import com.muthukumar.augur.core.design.Label
import dev.tint.Blank
import dev.tint.Button
import dev.tint.ButtonKind
import dev.tint.Chevron
import dev.tint.CodeBlock
import dev.tint.Divider
import dev.tint.Group
import dev.tint.HueMark
import dev.tint.Icons
import dev.tint.ListRow
import dev.tint.MenuOption
import dev.tint.PopupMenu
import dev.tint.Segmented
import dev.tint.SkeletonRows
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable
import dev.tint.rememberMenuAnchor
import kotlinx.coroutines.launch

/** What can be chosen about home from here; the rest is changed on home itself. */
data class HomeChoices(
    val quickActions: Boolean,
    /** Actions the user said never to suggest. */
    val hidden: List<Tile>,
    val capture: CaptureTarget?,
    val goingOn: Boolean,
    val doubleTap: Boolean,
    val lock: LockState,
)

/** [onDemand]: the accessibility service can be on just while it locks. */
data class LockState(val method: LockMethod, val ready: Boolean, val onDemand: Boolean)

/** What each page has to say on the way in; null while it is being read. */
data class HubLines(val wallpaper: String?, val places: String?, val permissions: String?, val data: String?, val log: String?)

/** What the chosen way to lock costs. */
internal fun lockWords(lock: LockState): String = when {
    lock.method == LockMethod.DEVICE_ADMIN ->
        "No accessibility service, so banking and payment apps don't object. Android asks for your PIN at the next unlock instead of your fingerprint."
    lock.onDemand -> "The accessibility service is on only for the moment it locks, so other apps don't see it. Your fingerprint keeps working."
    else -> "Your fingerprint keeps working, but some banking and payment apps refuse to open while an accessibility service is on. To have both, run this once from a computer:"
}

@Composable
internal fun HubPage(vm: SettingsViewModel, onBack: () -> Unit, onOpen: (SettingsPage) -> Unit, learnedCard: Modifier) {
    val context = LocalContext.current
    val learned by vm.learned.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val targets by vm.captureTargets.collectAsStateWithLifecycle()
    val wallpaper by vm.wallpaper.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val kept by vm.kept.collectAsStateWithLifecycle()
    val readUpTo by vm.readUpTo.collectAsStateWithLifecycle()
    HubContent(
        learned, home, targets,
        HubLines(
            wallpaper = wallpaper?.name,
            places = places?.let { all -> if (all.isEmpty()) "None yet" else countWords(all.size, "place") + if (all.any { it.place.name == null }) ", some without a name" else "" },
            permissions = permissionWords(permissions),
            data = kept?.let { "${countWords(it.launches, "launch", "launches")}, ${sizeWords(it.bytes)}, only on this phone" },
            log = readUpTo?.let { if (it == 0L) "Nothing read yet" else "Read up to ${momentWords(it, System.currentTimeMillis(), vm.zone)}" },
        ),
        HubActions(
            onBack, onOpen, vm::setQuickActions, vm::bringBack, vm::setCapture, vm::setGoingOn, vm::setDoubleTap, vm::setLockMethod,
            onLockSetup = { context.open(vm.lockIntent()) },
            onAddWidget = { context.openHome(SettingsLinks.OPEN_WIDGET_PICKER) },
        ),
        learnedCard,
    )
}

private fun Context.openHome(what: String) = startActivity(
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(SettingsLinks.EXTRA_OPEN, what),
)

internal class HubActions(
    val onBack: () -> Unit = {},
    val onOpen: (SettingsPage) -> Unit = {},
    val onQuickActions: (Boolean) -> Unit = {},
    val onBringBack: (Tile) -> Unit = {},
    val onCapture: (String?) -> Unit = {},
    val onGoingOn: (Boolean) -> Unit = {},
    val onDoubleTap: (Boolean) -> Unit = {},
    val onLockMethod: (LockMethod) -> Unit = {},
    val onLockSetup: () -> Unit = {},
    val onAddWidget: () -> Unit = {},
)

@Composable
internal fun HubContent(learned: LearnedRead, home: HomeChoices?, targets: List<CaptureTarget>, lines: HubLines, on: HubActions, learnedCard: Modifier = Modifier) {
    SettingsFrame("Settings", on.onBack) {
        item("learned") { LearnedCard(learned, learnedCard.pressable(scale = .98f) { on.onOpen(SettingsPage.Learned) }) }
        item("home") {
            Column {
                Label("Home")
                if (home == null) SkeletonRows(4) else {
                    HomeGroup(home, targets, on)
                    Text(
                        "To move, resize or hide a part of home, hold it there.",
                        style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp),
                    )
                }
            }
        }
        item("pages") {
            Column {
                Label("More")
                Group {
                    PageRow("Wallpaper", lines.wallpaper, "what's behind home", AugurIcons.Image, 320f, divider = false) { on.onOpen(SettingsPage.Wallpaper) }
                    PageRow("Places", lines.places, "your places", AugurIcons.Place, 150f) { on.onOpen(SettingsPage.Places) }
                    PageRow("Permissions", lines.permissions, "what's allowed", Icons.Shield, 230f) { on.onOpen(SettingsPage.Permissions) }
                    PageRow("Data", lines.data, "what's kept", AugurIcons.Database, 85f) { on.onOpen(SettingsPage.Data) }
                    PageRow("Log", lines.log, "the last read", Icons.Pulse, 25f) { on.onOpen(SettingsPage.Log) }
                }
            }
        }
    }
}

/** The way into the page about what Augur learned: the week's number over the last 28 days. */
@Composable
private fun LearnedCard(read: LearnedRead, modifier: Modifier) = Card(modifier) {
    val c = Tint.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("What Augur learned", style = Tint.type.label, color = c.ink2, modifier = Modifier.weight(1f))
        Chevron()
    }
    val learned = read.learned
    when {
        learned == null && read.problem != null -> {
            Text("Couldn't read your launches", style = Tint.type.cardTitle, modifier = Modifier.padding(top = 8.dp))
            Text(read.problem, style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        }
        learned == null -> Blank(null as String?, "your last 28 days", Modifier.padding(top = 12.dp).heightIn(min = 120.dp)) {}
        !learned.enoughDays -> {
            Text("Needs a few days", style = Tint.type.cardTitle, modifier = Modifier.padding(top = 8.dp))
            Text(needsDaysWords(learned.launches), style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        }
        else -> {
            val week = learned.days.lastWeek()
            Text(if (week.wanted == 0) "A quiet week" else week.words, style = Tint.type.pageTitle, modifier = Modifier.padding(top = 6.dp))
            Text(readyCaption(week), style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            DayColumns(learned.days, Modifier.fillMaxWidth().height(52.dp))
        }
    }
}

/** What the number of the last 7 days counts. */
internal fun readyCaption(week: Ready): String =
    if (week.wanted == 0) "You didn't look for an app on home in the last 7 days."
    else "apps you looked for on home were already in front of you in the last 7 days" + if (week.wanted > 10) " (%,d of %,d)".format(week.ready, week.wanted) else ""

@Composable
private fun HomeGroup(home: HomeChoices, targets: List<CaptureTarget>, on: HubActions) {
    var choosing by remember { mutableStateOf(false) }
    val anchor = rememberMenuAnchor()
    Group {
        SwitchRow("Quick actions", "Flashlight, timer, Wi-Fi and ${Tile.entries.size - 3} more: the likeliest wait in the search bar", home.quickActions, on.onQuickActions, divider = false)
        home.hidden.forEach { tile -> HiddenTileRow(tile.label, onBringBack = { on.onBringBack(tile) }) }
        ListRow(
            "Capture sends to", anchor.modifier, subtitle = home.capture?.let { "${it.label}, when you use the Capture action" } ?: "Asks the first time you use the Capture action", subtitleLines = 3,
            divider = true, trailing = { Chevron() }, onClick = { choosing = true },
        )
        SwitchRow("What's going on", "Music with its controls, calls and directions show on home. Music also shows when you usually listen", home.goingOn, on.onGoingOn)
        SwitchRow("Double-tap to lock", "Two taps on an empty part of home turn the screen off", home.doubleTap, on.onDoubleTap)
        LockChoice(home.lock, on)
        ListRow("Add a widget", subtitle = "Goes home and opens the widget picker", subtitleLines = 3, divider = true, trailing = { Chevron() }, onClick = on.onAddWidget)
    }
    PopupMenu(choosing, { choosing = false }, anchor = anchor.bounds) {
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            MenuOption("Ask the first time", selected = home.capture == null) { on.onCapture(null); choosing = false }
            targets.forEach { MenuOption(it.label, selected = it.pkg == home.capture?.pkg) { on.onCapture(it.pkg); choosing = false } }
        }
    }
}

@Composable
private fun HiddenTileRow(label: String, onBringBack: () -> Unit) {
    Divider()
    Column(Modifier.fillMaxWidth().heightIn(min = Tint.spacing.row).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = Tint.type.rowStrong, modifier = Modifier.weight(1f))
            Button("Bring back", onBringBack, small = true, kind = ButtonKind.Secondary)
        }
        Text("You said never to suggest it", style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun LockChoice(lock: LockState, on: HubActions) {
    val c = Tint.colors
    Divider()
    Column(Modifier.padding(vertical = 14.dp)) {
        Text("How to lock", style = Tint.type.rowStrong)
        Segmented(
            listOf("Accessibility", "Device admin"), lock.method.ordinal, { on.onLockMethod(LockMethod.of(it)) },
            Modifier.padding(vertical = 10.dp),
        )
        Text(lockWords(lock), style = Tint.type.caption, color = c.ink2)
        if (lock.method == LockMethod.ACCESSIBILITY && !lock.onDemand) GrantCommand()
        if (!lock.ready) {
            Text(
                "Not on yet, so nothing locks.",
                style = Tint.type.rowStrong, modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
            )
            Button("Turn it on", on.onLockSetup, Modifier.fillMaxWidth(), small = true)
        }
    }
}

@Composable
private fun GrantCommand() {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val command = "adb shell pm grant ${LocalContext.current.packageName} android.permission.WRITE_SECURE_SETTINGS"
    CodeBlock(command, Modifier.padding(top = 10.dp), language = "On your computer", onCopy = {
        scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Command", command).toClipEntry()) }
    })
}

@Composable
private fun PageRow(title: String, line: String?, waitingFor: String, icon: TintIcon, hue: Float, divider: Boolean = true, onClick: () -> Unit) {
    if (divider) Divider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = Tint.spacing.row).pressable(scale = .98f, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HueMark(hue, icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = Tint.type.rowStrong)
            Blank(line, waitingFor) { Text(it, style = Tint.type.caption, color = Tint.colors.ink2) }
        }
        Chevron()
    }
}
