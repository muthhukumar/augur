package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.feature.search.SearchMatcher
import dev.tint.FullScreenSheet
import dev.tint.ListRow
import dev.tint.OutlinedField
import dev.tint.StackColumn
import dev.tint.Text
import dev.tint.Tint

/** Chooses the app for dock slot [slot]; closed while it is null. */
@Composable
internal fun DockAppPicker(vm: HomeViewModel, slot: Int?, onClose: () -> Unit) {
    // The slot stays while the page slides away.
    var into by remember { mutableStateOf(slot) }
    if (slot != null) into = slot
    FullScreenSheet(slot != null, "App for the dock", onClose) {
        val apps by vm.apps.collectAsStateWithLifecycle()
        val dock by vm.dock.collectAsStateWithLifecycle()
        val filter = rememberTextFieldState()
        val free = remember(apps, dock) { apps.filter { a -> dock.none { it?.key == a.key } } }
        val shown = rememberMatches(free, filter) { it.label }
        Filter("Find an app", filter)
        if (shown.isEmpty()) NoMatch("No app is called \u201c${filter.text}\u201d")
        else StackColumn(shown.size) { i -> AppRow(vm, shown[i]) { into?.let { vm.chooseForDock(shown[i], it) } } }
    }
}

@Composable
private fun AppRow(vm: HomeViewModel, app: AppEntry, onClick: () -> Unit) =
    ListRow(app.label, leading = { AppIcon(app.key, 38.dp) { vm.icon(app, it) } }, onClick = onClick)

/** [all] that [filter] matches, the closest kind of match first; everything while nothing is typed. */
@Composable
internal fun <T> rememberMatches(all: List<T>, filter: TextFieldState, name: (T) -> String): List<T> {
    val prepared = remember(all) { all.map { it to SearchMatcher.prepare(name(it)) } }
    return remember(prepared, filter.text) {
        if (filter.text.isBlank()) return@remember all
        val typed = SearchMatcher.foldQuery(filter.text.toString())
        prepared.mapNotNull { (item, label) -> SearchMatcher.matchPrepared(label, typed)?.let { item to it.kind } }.sortedBy { it.second.ordinal }.map { it.first }
    }
}

@Composable
internal fun Filter(label: String, state: TextFieldState) =
    OutlinedField(label, state, Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp), background = Tint.colors.sheet)

@Composable
internal fun NoMatch(text: String) = Text(text, style = Tint.type.body, color = Tint.colors.ink2, modifier = Modifier.padding(vertical = 18.dp))
