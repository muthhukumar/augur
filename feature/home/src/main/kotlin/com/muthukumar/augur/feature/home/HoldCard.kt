package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.HourBars
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.MenuDivider
import dev.tint.MenuItem
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable

/** What an app's card knows besides the app itself. */
data class AppFacts(
    /** Opens in each hour of the day over the last 8 weeks. */
    val hours: List<Int>,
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
    fun notNow(entry: RowEntry)
    fun neverHere(entry: RowEntry)
    fun pin(app: AppEntry)
    fun unpin(app: AppEntry)
    fun info(app: AppEntry)
    fun uninstall(app: AppEntry)
    fun change(zone: HomeZone)
}

/**
 * The card that grows out of a held app: when you open it, with the reason it is there; what is
 * waiting in it; what it can do without being opened; and what you can do with it.
 */
@Composable
internal fun ColumnScope.HoldCard(
    held: Held.App, notes: List<Note>, hour: Int, now: Long, placeName: String?, placeKnown: Boolean, touch: HomeTouch, does: HoldTouch,
) {
    val c = Tint.colors
    val app = held.app
    val entry = held.entry
    val facts by produceState<AppFacts?>(null, app.key) { value = does.facts(app, entry) }
    val hue = rememberAppHue(app.key) { touch.icon(app, it) }
    Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (entry != null) EntryIcon(entry, 42.dp, 0, touch) else AppIcon(app.key, 42.dp) { touch.icon(app, it) }
        Column(Modifier.weight(1f)) {
            Text(entry?.label ?: app.label, style = Tint.type.cardTitle, color = c.ink, maxLines = 2)
            entry?.why?.let { Text(it, style = Tint.type.caption, color = c.ink2, modifier = Modifier.testTag("why")) }
        }
    }
    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp).heightIn(min = 74.dp)) {
        facts?.let { f ->
            HourBars(f.hours.ifEmpty { List(24) { 0 } }, hour, hue, Modifier.fillMaxWidth().height(34.dp))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                for (h in listOf("00", "06", "12", "18", "24")) Text(h, style = Tint.type.label.copy(fontSize = Tint.type.label.fontSize * .85f), color = c.ink3)
            }
            Text(opens(f.hours), style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
        }
    }

    if (notes.isNotEmpty()) {
        MenuDivider()
        for (n in notes.take(MAX_NOTES)) Waiting(n, now) { does.open(n) }
        if (notes.size > MAX_NOTES) Text(
            "${notes.size - MAX_NOTES} more in ${app.label}", style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
        )
    }

    val actions = facts?.actions.orEmpty().take(MAX_ACTIONS)
    if (actions.isNotEmpty()) {
        MenuDivider()
        for (a in actions) Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(scale = .98f) { does.open(a) }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppIcon(a.key, 26.dp) { does.icon(a, it) }
            Text(a.label, style = Tint.type.row, color = c.ink, maxLines = 1)
        }
    }

    MenuDivider()
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.Top) {
        if (entry != null) {
            Do(Icons.EyeOff, "Not now") { does.notNow(entry) }
            if (placeKnown) Do(AugurIcons.PlaceOff, "Never at ${placeName ?: "this place"}") { does.neverHere(entry) }
        }
        if (held.slot != null) Do(AugurIcons.Dock, "Take out") { does.unpin(app) } else Do(AugurIcons.Dock, "Keep in dock") { does.pin(app) }
        Do(Icons.Info, "App info") { does.info(app) }
        if (facts?.canUninstall == true) Do(Icons.Trash, "Uninstall") { does.uninstall(app) }
    }
    if (entry != null) MenuItem("Change this row", Icons.Sliders) { does.change(HomeZone.ROW) }
    else if (held.slot != null) MenuItem("Change the dock", Icons.Sliders) { does.change(HomeZone.DOCK) }
}

private const val MAX_NOTES = 3
private const val MAX_ACTIONS = 4

@Composable
private fun Waiting(n: Note, now: Long, onOpen: () -> Unit) {
    val c = Tint.colors
    Row(
        Modifier.fillMaxWidth().pressable(scale = .98f, onClick = onOpen).padding(horizontal = 18.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            n.title?.let { Text(it, style = Tint.type.rowStrong, color = c.ink, maxLines = 1) }
            n.text?.let { Text(it, style = Tint.type.caption, color = c.ink2, maxLines = 2) }
        }
        Text(ago(now - n.postTs), style = Tint.type.caption, color = c.ink3)
    }
}

/** One thing to do with the app: an icon over a word or two. */
@Composable
private fun RowScope.Do(icon: TintIcon, label: String, onClick: () -> Unit) {
    val c = Tint.colors
    Column(
        Modifier.weight(1f).pressable(scale = .94f, onClick = onClick).padding(horizontal = 2.dp, vertical = 10.dp).testTag("do:$label"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, tint = c.ink, size = 21.dp)
        Text(label, style = Tint.type.label.copy(fontSize = Tint.type.label.fontSize * .88f), color = c.ink2, maxLines = 2, align = TextAlign.Center)
    }
}

/** "84 opens in 8 weeks, most around 19:00". */
internal fun opens(hours: List<Int>): String {
    val n = hours.sum()
    val most = hours.withIndex().maxByOrNull { it.value }
    return when {
        n == 0 || most == null -> "Not opened in the last 8 weeks"
        n == 1 -> "1 open in 8 weeks, around %02d:00".format(most.index)
        else -> "$n opens in 8 weeks, most around %02d:00".format(most.index)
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
