package com.muthukumar.augur.feature.settings

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AugurIcons
import dev.tint.Badge
import dev.tint.Button
import dev.tint.ButtonKind
import dev.tint.DetailsList
import dev.tint.EmptyState
import dev.tint.FullScreenSheet
import dev.tint.HueMark
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.OutlinedField
import dev.tint.SkeletonRows
import dev.tint.StackColumn
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable

@Composable
internal fun PlacesPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val places by vm.places.collectAsStateWithLifecycle()
    PlacesContent(places, vm::icon, onBack, vm::renamePlace, vm::allowAt)
}

@Composable
internal fun PlacesContent(
    places: List<PlaceRow>?,
    icon: suspend (AppEntry, Int) -> Bitmap?,
    onBack: () -> Unit = {},
    onRename: (Place, String) -> Unit = { _, _ -> },
    onAllow: (Place, BlockedApp) -> Unit = { _, _ -> },
) {
    val c = Tint.colors
    var naming by rememberSaveable { mutableStateOf<Long?>(null) }
    val name = rememberTextFieldState()
    val row = places?.firstOrNull { it.place.id == naming }
    fun save() { row?.let { onRename(it.place, name.text.toString()) }; naming = null }
    SettingsFrame("Places", onBack, overlay = {
        FullScreenSheet(row != null, "Name this place", onClose = { naming = null }, action = { Button("Save", ::save, small = true) }) {
            OutlinedField(
                "Name", name, placeholder = "Home, work, the gym", inputTransformation = InputTransformation.maxLength(32), onSubmit = ::save, background = c.sheet,
                helper = "Leave it empty to take the name away.",
            )
            if (row != null) DetailsList(
                listOfNotNull(
                    "Visits" to "%,d".format(row.place.visitCount),
                    "Known by" to if (row.place.bssids.isNotEmpty()) "Wi-Fi" else "Location",
                    if (row.here) "Now" to "You're here" else null,
                ),
                Modifier.padding(top = 18.dp, start = 4.dp, end = 4.dp),
            )
        }
    }) {
        if (places == null) { item("reading") { SkeletonRows(3) }; return@SettingsFrame }
        if (places.isEmpty()) {
            item("none") { EmptyState("No places yet", "Augur knows a place once you've been there on two separate days, with location allowed.", AugurIcons.Place, 150f) }
            return@SettingsFrame
        }
        item("about") {
            Text(
                "Where you've been on two days or more. What you open can depend on where you are. Tap a place to name it.",
                style = Tint.type.body, color = c.ink2, modifier = Modifier.padding(start = 2.dp, end = 2.dp, bottom = 6.dp),
            )
        }
        items(places, key = { it.place.id }) { p ->
            StackColumn(1 + p.blocked.size, Modifier.padding(top = Tint.spacing.gap)) { i ->
                if (i == 0) PlaceTile(p, onClick = { name.setTextAndPlaceCursorAtEnd(p.place.name.orEmpty()); naming = p.place.id })
                else {
                    val blocked = p.blocked[i - 1]
                    BlockedTile(blocked, icon, onAllow = { onAllow(p.place, blocked) })
                }
            }
        }
    }
}

@Composable
private fun PlaceTile(p: PlaceRow, onClick: () -> Unit) {
    val c = Tint.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Tint.spacing.row).pressable(scale = .98f, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HueMark(150f, if (p.place.bssids.isNotEmpty()) Icons.Wifi else AugurIcons.Place)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(placeName(p.place), style = Tint.type.rowStrong, modifier = Modifier.weight(1f, fill = false))
                if (p.here) Badge("Here now", 150f)
            }
            Text(placeWords(p.place), style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 2.dp))
        }
        Icon(Icons.Pen, tint = c.ink3, size = 18.dp)
    }
}

@Composable
private fun BlockedTile(blocked: BlockedApp, icon: suspend (AppEntry, Int) -> Bitmap?, onAllow: () -> Unit) {
    val c = Tint.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Tint.spacing.row).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        blocked.app?.let { app -> AppIcon(app.key, 40.dp) { icon(app, it) } } ?: HueMark(150f, AugurIcons.PlaceOff)
        Column(Modifier.weight(1f)) {
            Text(blocked.label, style = Tint.type.rowStrong)
            Text("Never suggested here", style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 2.dp))
        }
        Button("Allow", onAllow, small = true, kind = ButtonKind.Secondary)
    }
}
