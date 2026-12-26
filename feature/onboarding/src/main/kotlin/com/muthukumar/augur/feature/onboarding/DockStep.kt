package com.muthukumar.augur.feature.onboarding

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Card
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.FullScreenSheet
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.ListRow
import dev.tint.OutlinedField
import dev.tint.StackColumn
import dev.tint.Text
import dev.tint.TextButton
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable

@Composable
internal fun DockStep(dock: DockSetup?, icon: suspend (AppEntry, Int) -> Bitmap?, onPick: (slot: Int) -> Unit, onRemove: (slot: Int) -> Unit) {
    val known = dock?.msADay?.isNotEmpty() == true
    Words(
        "Your dock", "Five apps that stay put",
        if (dock == null || known) "The rest of home changes with the moment; the dock doesn't. These are the apps you use most. Tap one to change it."
        else "The rest of home changes with the moment; the dock doesn't. Pick the apps you want in it.",
    )
    Card {
        UsageBars(dock?.slots ?: List(5) { null }, dock?.msADay, icon)
        Caption(
            when {
                dock == null -> "Reading which apps you used most in the last 30 days."
                known -> "Time in each app a day, over the last 30 days."
                else -> "Android has no app use on record yet."
            },
        )
    }
    if (dock == null) return
    Spacer(Modifier.height(Tint.spacing.gap))
    StackColumn(dock.slots.size) { slot ->
        val app = dock.slots[slot]
        if (app == null) ListRow("Add an app", leading = { EmptyPlace(Icons.Plus) }, onClick = { onPick(slot) })
        else AppRow(app, timeADay(dock.msADay[app.pkg] ?: 0L), icon, onClick = { onPick(slot) }) {
            IconButton(Icons.Close, "Take ${app.label} out of the dock", { onRemove(slot) }, tint = Tint.colors.ink2)
        }
    }
}

/** An app and what there is to say about it. Unlike a [ListRow], a long name is never cut. */
@Composable
private fun AppRow(app: AppEntry, detail: String?, icon: suspend (AppEntry, Int) -> Bitmap?, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Tint.spacing.row).pressable(scale = .98f, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AppIcon(app.key, 40.dp) { icon(app, it) }
        Column(Modifier.weight(1f)) {
            Text(app.label, style = Tint.type.rowStrong)
            if (detail != null) Text(detail, style = Tint.type.caption, color = Tint.colors.ink2)
        }
        trailing()
    }
}

@Composable
private fun EmptyPlace(icon: TintIcon? = null) {
    Box(Modifier.size(40.dp).clip(CircleShape).border(1.5.dp, Tint.colors.line2, CircleShape), contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, tint = Tint.colors.ink2, size = 20.dp)
    }
}

/** Apps in a dock, each with a bar for how long it is used a day; a null app is an empty place. Null [msADay] is still being read. */
@Composable
internal fun UsageBars(apps: List<AppEntry?>, msADay: Map<String, Long>?, icon: suspend (AppEntry, Int) -> Bitmap?) {
    val c = Tint.colors
    fun ms(app: AppEntry?) = msADay?.get(app?.pkg) ?: 0L
    val most = apps.maxOf(::ms)
    val drawn = rememberDrawn(msADay != null)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
        if (msADay == null || most > 0) Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp).height(76.dp), verticalAlignment = Alignment.Bottom) {
            apps.forEach { app ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                    if (app != null && ms(app) > 0) {
                        val hue = rememberAppHue(app.key) { icon(app, it) }
                        val height = (76f * ms(app) / most).coerceAtLeast(6f) * drawn
                        Box(Modifier.width(28.dp).height(height.dp).clip(Tint.shapes.small).background(hue?.let { c.hue(it).mark } ?: c.ink3))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().clip(Tint.shapes.card).background(c.surface2).padding(8.dp)) {
            apps.forEach { app ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (app != null) AppIcon(app.key, 40.dp) { icon(app, it) } else EmptyPlace()
                }
            }
        }
    }
}

/** Rows shown before "Show all": the sheet isn't lazy, and the most used apps come first. */
private const val PICKER_PREVIEW = 20

@Composable
internal fun DockPicker(visible: Boolean, dock: DockSetup, icon: suspend (AppEntry, Int) -> Bitmap?, onPick: (AppEntry) -> Unit, onClose: () -> Unit) {
    val query = rememberTextFieldState()
    var all by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (!visible) {
            query.clearText()
            all = false
        }
    }
    FullScreenSheet(visible, "Choose an app", onClose) {
        val c = Tint.colors
        OutlinedField("Find an app", query, background = c.sheet)
        val typed = query.text.trim()
        val found = dock.apps.filter { it.label.contains(typed, ignoreCase = true) }
        val shown = if (all) found else found.take(PICKER_PREVIEW)
        if (found.isEmpty()) Text(
            "No app is called “$typed”.", style = Tint.type.body, color = c.ink2, align = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
        ) else StackColumn(
            shown.size, Modifier.padding(top = Tint.spacing.gap),
            footer = if (shown.size == found.size) null else ({
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
                    TextButton("Show all ${found.size}", { all = true })
                }
            }),
        ) { i ->
            val app = shown[i]
            val detail = listOfNotNull("In the dock".takeIf { dock.slots.any { it?.pkg == app.pkg } }, dock.msADay[app.pkg]?.let(::timeADay))
            AppRow(app, detail.joinToString(" · ").ifEmpty { null }, icon, onClick = { onPick(app) })
        }
    }
}
