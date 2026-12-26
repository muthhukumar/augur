package com.muthukumar.augur.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.LogRetention
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Card
import com.muthukumar.augur.core.design.Label
import dev.tint.Blank
import dev.tint.BottomDialog
import dev.tint.Button
import dev.tint.ButtonKind
import dev.tint.DetailsList
import dev.tint.Group
import dev.tint.HueMark
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.MarkScene
import dev.tint.MessageKind
import dev.tint.RadioGroup
import dev.tint.RadioRow
import dev.tint.RollingText
import dev.tint.Stage
import dev.tint.StopScene
import dev.tint.Text
import dev.tint.Tint
import java.time.ZoneId

/** What Augur keeps on the phone. [since] is when the first of it happened; [retentionDays] 0 keeps it for good. */
data class Kept(
    val launches: Int,
    val since: Long?,
    val events: Int,
    val notifications: Int,
    val places: Int,
    val bytes: Long,
    val retentionDays: Int,
)

/** What is being done to the data, or waits for an answer. */
sealed interface DataWork {
    val running: Boolean get() = false

    /** Keeping [days] days would delete [older] launches now. */
    data class AskRetention(val days: Int, val older: Int) : DataWork
    data class Pruning(val days: Int) : DataWork { override val running get() = true }
    data class Exporting(val bytes: Long?) : DataWork { override val running get() = true }
    /** A copy of [bytes] was handed to the share sheet. */
    data class Exported(val bytes: Long) : DataWork
    data class Erasing(val what: Kept?) : DataWork { override val running get() = true }
    class Failed(val title: String, val why: String, val retry: () -> Unit) : DataWork
}

internal class DataActions(
    val onBack: () -> Unit = {},
    val onRetention: (Int) -> Unit = {},
    val onKeepFor: (Int) -> Unit = {},
    val onExport: () -> Unit = {},
    val onErase: () -> Unit = {},
    val onDismiss: () -> Unit = {},
)

@Composable
internal fun DataPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val kept by vm.kept.collectAsStateWithLifecycle()
    val work by vm.dataWork.collectAsStateWithLifecycle()
    DataContent(kept, work, vm.zone, DataActions(onBack, vm::chooseRetention, vm::keepFor, vm::export, vm::erase, vm::dismissWork))
}

@Composable
internal fun DataContent(kept: Kept?, work: DataWork?, zone: ZoneId, on: DataActions) {
    var erasing by rememberSaveable { mutableStateOf(false) }
    val busy = work?.running == true
    SettingsFrame("Data", on.onBack, overlay = {
        val ask = work as? DataWork.AskRetention
        BottomDialog(
            ask != null, "Delete what is older?",
            ask?.let { "${countWords(it.older, "launch is", "launches are")} older than ${retentionWords(it.days)}. They are deleted now, with everything else logged then, and can't be brought back." }.orEmpty(),
            "Delete them", onConfirm = { ask?.let { on.onKeepFor(it.days) } }, onDismiss = on.onDismiss, icon = Icons.Trash,
        )
        BottomDialog(
            erasing, "Erase everything it learned?",
            "This deletes the log of what you opened and when, notification counts, your places and their names, the apps you said never to suggest at a place, and all that was learned from them. " +
                "Your dock, widgets, home's layout, quick actions and wallpaper stay. It can't be undone.",
            "Erase", onConfirm = { erasing = false; on.onErase() }, onDismiss = { erasing = false }, icon = Icons.Trash,
        )
    }) {
        if (work is DataWork.Failed) item("failed") {
            Card(Modifier.padding(bottom = 14.dp)) { StopScene(work.title, work.why, "Try again", work.retry, other = "Not now", onOther = on.onDismiss) }
        }
        item("kept") { KeptCard(kept, work, zone) }
        item("retention") {
            Column {
                Label("How long it's kept")
                Group {
                    RadioGroup {
                        (listOf(0) + LogRetention.OPTIONS).forEach { days ->
                            RadioRow(retentionWords(days), kept?.retentionDays == days, { if (kept != null && kept.retentionDays != days) on.onRetention(days) }, enabled = !busy)
                        }
                    }
                }
                Text(
                    "Older launches, notifications and visits are deleted once a day. Augur learns from the last 8 weeks, so every choice keeps enough.",
                    style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp),
                )
            }
        }
        item("export") {
            Column {
                Label("A copy")
                ExportCard(work, busy, on.onExport)
            }
        }
        item("erase") {
            Column {
                Label("Start again")
                Card {
                    Text("Erase everything Augur learned from you. Your home stays as it is.", style = Tint.type.row)
                    Button("Erase", { erasing = true }, Modifier.fillMaxWidth().padding(top = 14.dp), kind = ButtonKind.Danger, icon = Icons.Trash, enabled = !busy)
                }
            }
        }
    }
}

/** What is kept, in numbers. Deleting plays here, where the numbers change. */
@Composable
private fun KeptCard(kept: Kept?, work: DataWork?, zone: ZoneId) = Card {
    val c = Tint.colors
    val deleting = work.takeIf { it is DataWork.Erasing || it is DataWork.Pruning }
    Stage(deleting, rest = {
        Blank(kept, "what is kept", Modifier.heightIn(min = 260.dp)) { k ->
            Column {
                RollingText("%,d".format(k.launches), style = Tint.type.pageTitle)
                Text(
                    if (k.since == null) "launches kept" else "launches kept since ${dateWords(k.since, zone)}",
                    style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
                )
                DetailsList(
                    listOf(
                        "Events logged" to "%,d".format(k.events),
                        "Notifications" to "%,d".format(k.notifications),
                        "Places" to "%,d".format(k.places),
                        "Space used" to sizeWords(k.bytes),
                    ),
                )
                Text(
                    "All of it is encrypted and stays on this phone. No words from notifications, no songs, no event titles and no contacts are in it.",
                    style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }) {
        when (it) {
            is DataWork.Pruning -> MarkScene("Deleting what is older", "Keeping ${retentionWords(it.days).lowercase()} of launches, notifications and visits") { HueMark(85f, Icons.Clock, size = 52.dp) }
            is DataWork.Erasing -> MarkScene(
                "Erasing", it.what?.let { k -> "${countWords(k.launches, "launch", "launches")}, ${countWords(k.places, "place")} and all that was learned from them" } ?: "The log and all that was learned from it",
            ) { HueMark(MessageKind.Error.hue, Icons.Trash, size = 52.dp) }
            else -> Unit
        }
    }
}

@Composable
private fun ExportCard(work: DataWork?, busy: Boolean, onExport: () -> Unit) = Card {
    val c = Tint.colors
    Stage(work as? DataWork.Exporting, rest = {
        Column {
            Text("Save or send a copy of everything above, as one database file.", style = Tint.type.row)
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Warn, tint = c.hue(MessageKind.Warning.hue).accent, size = 18.dp)
                Text("The copy isn't encrypted. Anyone who has it can read what you opened, when and where.", style = Tint.type.caption, color = c.ink2, modifier = Modifier.weight(1f))
            }
            Button("Export a copy", onExport, Modifier.fillMaxWidth().padding(top = 14.dp), icon = Icons.Send, kind = ButtonKind.Secondary, enabled = !busy)
            if (work is DataWork.Exported) Text(
                "Copied ${sizeWords(work.bytes)}. Choose where it goes in the share sheet.",
                style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 10.dp),
            )
        }
    }) { step ->
        MarkScene("Writing the copy", step.bytes?.let { "${sizeWords(it)}, without the encryption" } ?: "Without the encryption") { HueMark(85f, AugurIcons.Database, size = 52.dp) }
    }
}
