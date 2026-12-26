package com.muthukumar.augur.feature.settings

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Card
import com.muthukumar.augur.core.design.HourBars
import dev.tint.Blank
import dev.tint.Button
import dev.tint.ButtonKind
import dev.tint.DetailsList
import dev.tint.EmptyState
import dev.tint.HueMark
import dev.tint.Icons
import dev.tint.InlineMessage
import dev.tint.MessageKind
import dev.tint.Text
import dev.tint.Tint
import dev.tint.rememberSectionState
import dev.tint.section
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun LogPage(vm: SettingsViewModel, onBack: () -> Unit, onPermissions: () -> Unit) {
    val read by vm.usageRead.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    LifecycleResumeEffect(vm) { vm.readUsage(); onPauseOrDispose {} }
    LogContent(read, today, vm.zone, System.currentTimeMillis(), vm::icon, onBack, vm::readUsage, onPermissions)
}

@Composable
internal fun LogContent(
    read: UsageRead?,
    log: LogState?,
    zone: ZoneId,
    now: Long,
    icon: suspend (AppEntry, Int) -> Bitmap?,
    onBack: () -> Unit = {},
    onRead: () -> Unit = {},
    onPermissions: () -> Unit = {},
) {
    val sections = rememberSectionState()
    SettingsFrame("Log", onBack, sections) {
        when (read) {
            UsageRead.NotAllowed -> item("access") {
                InlineMessage("Augur can't read your usage", "Usage access is off, so nothing new is logged.", MessageKind.Warning, Modifier.padding(bottom = 14.dp), action = "Permissions", onAction = onPermissions)
            }
            is UsageRead.Failed -> item("failed") {
                InlineMessage("Couldn't read your usage", "${read.why} What was logged before is still here.", MessageKind.Error, Modifier.padding(bottom = 14.dp), action = "Read again", onAction = onRead)
            }
            is UsageRead.Reading, is UsageRead.Done, null -> item("read") { ReadCard(read, zone, now, onRead) }
        }
        if (log == null) return@SettingsFrame
        item("now") {
            Card(Modifier.padding(top = Tint.spacing.gap)) {
                Text("Now", style = Tint.type.label, color = Tint.colors.ink2, modifier = Modifier.padding(bottom = 4.dp))
                DetailsList(listOf("Place" to log.place, "Moving" to log.motion, "Notifications logged" to "%,d".format(log.notifications)))
            }
        }
        item("hours") { TodayCard(log, Instant.ofEpochMilli(now).atZone(zone).hour) }
        section("launches", "Today", log.rows, sections, itemKey = { it.id }, preview = 12) { row -> LaunchLine(row, icon) }
        section("gaps", "Gaps", log.gaps, sections, itemKey = { it.start }) { gap ->
            TextRow(
                gapWords(gap, now, zone),
                if (gap.end == null) "Nothing has come after it yet" else "The phone was in use, but Android gave no record of it",
            )
        }
        if (log.gaps.isEmpty()) item("no-gaps") {
            Text("No gaps: everything since the first day is recorded.", style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 18.dp))
        }
    }
}

/** When the phone's usage was last read, and what was in it. */
@Composable
private fun ReadCard(read: UsageRead?, zone: ZoneId, now: Long, onRead: () -> Unit) = Card {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        HueMark(25f, Icons.Pulse)
        Column(Modifier.weight(1f)) {
            val done = read as? UsageRead.Done
            Text(if (done == null) "Reading your usage" else "Read at ${clockWords(done.at, zone)}", style = Tint.type.rowStrong)
            val from = (read as? UsageRead.Reading)?.upTo ?: 0
            Blank(done, if (from == 0L) "the last 7 days" else "since ${momentWords(from, now, zone)}", Modifier.padding(top = 2.dp).heightIn(min = 22.dp)) {
                Text(readWords(it), style = Tint.type.caption, color = Tint.colors.ink2)
            }
        }
    }
    if (read is UsageRead.Done && read.result.gap) Text(
        "Part of the time since the last read is missing. It's listed under Gaps.",
        style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 10.dp),
    )
    Button("Read again", onRead, Modifier.fillMaxWidth().padding(top = 14.dp), small = true, kind = ButtonKind.Secondary, enabled = read is UsageRead.Done)
}

@Composable
private fun TodayCard(log: LogState, hour: Int) {
    if (log.rows.isEmpty()) return EmptyState("Nothing opened today", "The apps you open show here with the time and where you opened them from.", AugurIcons.Database, 25f)
    Card(Modifier.padding(top = Tint.spacing.gap)) {
        val c = Tint.colors
        Text(countWords(log.rows.size, "launch", "launches"), style = Tint.type.cardTitle)
        Text("Today, hour by hour", style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
        HourBars(log.hours, hour, 25f, Modifier.fillMaxWidth().height(64.dp))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics {}) {
            listOf("00", "06", "12", "18").forEach { Text(it, style = Tint.type.label, color = c.ink3, modifier = Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun LaunchLine(row: LogRow, icon: suspend (AppEntry, Int) -> Bitmap?) = TextRow(
    row.label, row.detail,
    leading = { row.app?.let { app -> AppIcon(app.key, 36.dp) { icon(app, it) } } ?: HueMark(25f, Icons.Package, size = 36.dp) },
    trailing = { Text(row.time, style = Tint.type.label, color = Tint.colors.ink2) },
)

/** A list row whose title may wrap, unlike Tint's ListRow. */
@Composable
private fun TextRow(
    title: String,
    detail: String,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) = Row(
    Modifier.fillMaxWidth().heightIn(min = Tint.spacing.row).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    leading?.invoke()
    Column(Modifier.weight(1f)) {
        Text(title, style = Tint.type.rowStrong)
        Text(detail, style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 2.dp))
    }
    trailing?.invoke()
}
