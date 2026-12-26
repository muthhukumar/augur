package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muthukumar.augur.core.context.AppDays
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Limit
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AppSign
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Ground
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.MenuDivider
import dev.tint.Text
import dev.tint.TextButton
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable

/** What an app's card knows besides the app itself. */
data class AppFacts(
    /** Its opens on each of the last days. */
    val days: AppDays,
    /** What it offers to do from outside. */
    val actions: List<ShortcutEntry>,
    val canUninstall: Boolean,
)

/** What an app's card does. */
internal interface HoldTouch {
    suspend fun facts(app: AppEntry, entry: RowEntry?): AppFacts
    suspend fun icon(shortcut: ShortcutEntry, px: Int): Bitmap?
    fun open(note: Note)
    fun open(action: ShortcutEntry)
    /** Null takes the limit away. */
    fun limit(app: AppEntry, most: Int?)
    fun notNow(entry: RowEntry)
    fun neverHere(entry: RowEntry)
    fun pin(app: AppEntry)
    fun unpin(app: AppEntry)
    fun info(app: AppEntry)
    fun uninstall(app: AppEntry)
    fun change(zone: HomeZone)
}

/** What a held app's card stands on: its own colour. */
@Composable
internal fun cardGround(app: AppEntry, touch: HomeTouch): Ground = rememberAppHue(app.key) { touch.icon(app, it) }?.let(Grounds::deep) ?: Grounds.paper

/**
 * The card that grows out of a held app: how often he opened it today and on the days before, with his limit as a
 * line he can drag; what is waiting in it; what it can do without being opened; and what he can do with it.
 */
@Composable
internal fun ColumnScope.HoldCard(
    held: Held.App, limit: Limit?, notes: List<Note>, now: Long, placeName: String?, placeKnown: Boolean, ground: Ground, touch: HomeTouch, does: HoldTouch,
) {
    val app = held.app
    val entry = held.entry
    val facts by produceState<AppFacts?>(null, app.key) { value = does.facts(app, entry) }
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        if (entry?.shortcut != null) EntryIcon(entry, 34.dp, touch)
        else AppSign(app.key, 24.dp, ground.ink, load = { touch.sign(app, it) }) { AppIcon(app.key, 34.dp) { touch.icon(app, it) } }
        Column(Modifier.weight(1f)) {
            Text(entry?.label ?: app.label, style = Tint.type.rowStrong, color = ground.ink, maxLines = 2)
            entry?.why?.let { Text(it, style = Tint.type.caption, color = ground.ink2, modifier = Modifier.testTag("why")) }
        }
    }
    // The card has its size from the start, so nothing jumps when the numbers arrive.
    Column(Modifier.fillMaxWidth().heightIn(min = 282.dp).padding(horizontal = 20.dp)) { facts?.let { Opens(app, it.days, limit, ground, does) } }

    if (notes.isNotEmpty()) {
        MenuDivider()
        for (n in notes.take(MAX_NOTES)) Waiting(n, now, ground) { does.open(n) }
        if (notes.size > MAX_NOTES) Text(
            "${notes.size - MAX_NOTES} more in ${app.label}", style = Tint.type.caption, color = ground.ink2, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }

    val actions = facts?.actions.orEmpty().take(MAX_ACTIONS)
    if (actions.isNotEmpty()) {
        MenuDivider()
        for (a in actions) Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(scale = .98f) { does.open(a) }.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppIcon(a.key, 26.dp) { does.icon(a, it) }
            Text(a.label, style = Tint.type.row, color = ground.ink, maxLines = 1)
        }
    }

    MenuDivider()
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
        if (entry != null) {
            Do(Icons.EyeOff, "Not now", ground) { does.notNow(entry) }
            if (placeKnown) Do(AugurIcons.PlaceOff, "Never at ${placeName ?: "this place"}", ground) { does.neverHere(entry) }
        }
        if (held.slot != null) Do(AugurIcons.Dock, "Take out", ground) { does.unpin(app) } else Do(AugurIcons.Dock, "Keep in dock", ground) { does.pin(app) }
        Do(Icons.Info, "App info", ground) { does.info(app) }
        if (facts?.canUninstall == true) Do(Icons.Trash, "Uninstall", ground) { does.uninstall(app) }
        if (entry != null) Do(Icons.Sliders, "This row", ground) { does.change(HomeZone.ROW) }
        else if (held.slot != null) Do(Icons.Sliders, "The dock", ground) { does.change(HomeZone.DOCK) }
    }
}

/** How often he opens the app, and the line he can hold himself to. Nothing happens past it: it only shows. */
@Composable
private fun Opens(app: AppEntry, days: AppDays, limit: Limit?, ground: Ground, does: HoldTouch) {
    var most by remember(limit?.most) { mutableStateOf(limit?.most) }
    val today = days.today.size
    Row(Modifier.padding(top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$today", style = Tint.type.bigNumber.copy(fontSize = 62.sp, lineHeight = 56.sp), color = ground.ink)
        Column(Modifier.weight(1f).padding(bottom = 3.dp)) {
            Text(if (today == 1) "time today" else "times today", style = Tint.type.rowStrong, color = ground.ink)
            Text(most?.let { "Your limit is $it a day" } ?: "No limit", style = Tint.type.caption, color = ground.ink2)
        }
        if (most != null) TextButton("Take it away", { most = null; does.limit(app, null) }, color = ground.ink)
    }
    LimitChart(days, most, ground, onChange = { most = it }, onDone = { most?.let { does.limit(app, it) } })
    Text(meaning(days, most), style = Tint.type.caption, color = ground.ink2, modifier = Modifier.padding(top = 10.dp).heightIn(min = 36.dp).testTag("meaning"))
}

/** What a limit of [most] would have meant on the days behind him. */
internal fun meaning(days: AppDays, most: Int?): String {
    val n = days.days.size
    if (n == 0) return if (most == null) "Drag the line to set a limit. Augur doesn't know a whole day of this app yet." else "Augur doesn't know a whole day of this app yet."
    if (most == null) return "Each bar is a day. Usually it is ${days.usual()} times. Drag the line to set a limit."
    val past = days.past(most) ?: return if (n == 1) "You stayed under this yesterday." else "You stayed under this on all $n days."
    val when_ = "%02d:%02d".format(past.minute / 60 % 24, past.minute % 60)
    return if (past.days == n) "You went past this on all $n days, usually at $when_." else "You went past this on ${past.days} of $n days, usually at $when_."
}

private const val MAX_NOTES = 3
private const val MAX_ACTIONS = 4

@Composable
private fun Waiting(n: Note, now: Long, ground: Ground, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(scale = .98f, onClick = onOpen).padding(horizontal = 20.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            n.title?.let { Text(it, style = Tint.type.rowStrong, color = ground.ink, maxLines = 1) }
            n.text?.let { Text(it, style = Tint.type.caption, color = ground.ink2, maxLines = 2) }
        }
        Text(ago(now - n.postTs), style = Tint.type.caption, color = ground.ink2)
    }
}

/** One thing to do with the app: an icon over a word or two. */
@Composable
private fun RowScope.Do(icon: TintIcon, label: String, ground: Ground, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).pressable(scale = .94f, onClick = onClick).padding(horizontal = 2.dp, vertical = 10.dp).testTag("do:$label"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, tint = ground.ink, size = 21.dp)
        Text(label, style = Tint.type.label.copy(fontSize = Tint.type.label.fontSize * .88f), color = ground.ink2, maxLines = 2, align = TextAlign.Center)
    }
}

internal fun ago(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> "now"
        min < 60 -> "$min min"
        min < 24 * 60 -> "${min / 60} h"
        else -> "${min / (24 * 60)} d"
    }
}
