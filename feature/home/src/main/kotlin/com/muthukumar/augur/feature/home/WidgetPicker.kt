package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.data.SpanLimits
import com.muthukumar.augur.core.design.AppIcon
import dev.tint.FullScreenSheet
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.ListRow
import dev.tint.StackColumn
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The widgets one app offers. */
private data class Offer(val pkg: String, val name: String, val app: AppEntry?, val widgets: List<Choice>)
private data class Choice(val info: AppWidgetProviderInfo, val name: String, val size: SpanLimits)

/**
 * Every app that has widgets. Tap one to see them as they look; tap a widget to put it on home, where
 * its own menu sizes it and a drag moves it.
 */
@Composable
internal fun WidgetPicker(vm: HomeViewModel, visible: Boolean, onAdd: (AppWidgetProviderInfo) -> Unit, onClose: () -> Unit) {
    FullScreenSheet(visible, "Add a widget", onClose) {
        val context = LocalContext.current
        val apps by vm.apps.collectAsStateWithLifecycle()
        val grid by vm.widgets.grid.collectAsStateWithLifecycle()
        val refused by vm.refused.collectAsStateWithLifecycle()
        val offers by produceState<List<Offer>?>(null, apps, grid) { value = grid?.let { withContext(Dispatchers.IO) { offers(context, vm, apps, it) } } }
        val filter = rememberTextFieldState()
        var open by remember { mutableStateOf<String?>(null) }
        val all = offers ?: return@FullScreenSheet
        val shown = rememberMatches(all, filter) { it.name }

        Filter("Find an app", filter)
        if (all.isEmpty()) NoMatch("No app on this phone has widgets")
        else if (shown.isEmpty()) NoMatch("No app called \u201c${filter.text}\u201d has widgets")
        else StackColumn(shown.size) { i ->
            val offer = shown[i]
            // One match left: it is the one you were looking for.
            val expanded = open == offer.pkg || shown.size == 1
            key(offer.pkg) {
                Column {
                    ListRow(
                        offer.name, subtitle = if (offer.widgets.size == 1) "1 widget" else "${offer.widgets.size} widgets",
                        leading = { if (offer.app != null) AppIcon(offer.app.key, 38.dp) { vm.icon(offer.app, it) } else Icon(Icons.Package, tint = Tint.colors.ink2) },
                        trailing = { Icon(Icons.ChevronDown, Modifier.rotate(if (expanded) 180f else 0f), tint = Tint.colors.ink3) },
                        onClick = { open = if (expanded) null else offer.pkg },
                    )
                    AnimatedVisibility(
                        expanded, enter = expandVertically(Tint.motion.page()) + fadeIn(Tint.motion.page()), exit = shrinkVertically(Tint.motion.page()) + fadeOut(Tint.motion.page()),
                    ) {
                        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (w in offer.widgets) Widget(w, refused == w.info.provider.flattenToString()) { onAdd(w.info) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Widget(w: Choice, refused: Boolean, onAdd: () -> Unit) {
    val c = Tint.colors
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, w.info) { value = withContext(Dispatchers.IO) { picture(context, w.info) } }
    Column(
        Modifier.fillMaxWidth().pressable(scale = .98f, onClick = onAdd).testTag("widget:${w.name}").clip(Tint.shapes.card).background(c.surface2).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Drawn as high as it is on home, up to three rows.
        Box(Modifier.fillMaxWidth().height((56 * w.size.defY.coerceAtMost(3)).dp), contentAlignment = Alignment.Center) {
            picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(w.name, style = Tint.type.rowStrong, color = c.ink, maxLines = 2)
                Text("${w.size.defX} × ${w.size.defY}", style = Tint.type.caption, color = c.ink2)
            }
            Icon(Icons.Plus, tint = c.ink)
        }
        if (refused) Text("Android didn't let Augur add this one", style = Tint.type.caption, color = c.error)
    }
}

private fun offers(context: Context, vm: HomeViewModel, apps: List<AppEntry>, grid: GridSpec): List<Offer> {
    val byPkg = apps.associateBy { it.pkg }
    return vm.widgetHost.providers().groupBy { it.provider.packageName }.map { (pkg, all) ->
        val name = byPkg[pkg]?.label ?: runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)
        Offer(pkg, name, byPkg[pkg], all.map { Choice(it, it.loadLabel(context.packageManager), vm.widgets.limitsOf(it, grid)) }.sortedBy { it.name.lowercase() })
    }.sortedBy { it.name.lowercase() }
}

/** The picture the app gives of its widget, else its icon. */
private fun picture(context: Context, info: AppWidgetProviderInfo): ImageBitmap? = runCatching {
    val density = context.resources.displayMetrics.densityDpi
    val d = info.loadPreviewImage(context, density) ?: info.loadIcon(context, density) ?: return null
    d.toBitmap(d.intrinsicWidth.takeIf { it > 0 } ?: 256, d.intrinsicHeight.takeIf { it > 0 } ?: 256).asImageBitmap()
}.getOrNull()
