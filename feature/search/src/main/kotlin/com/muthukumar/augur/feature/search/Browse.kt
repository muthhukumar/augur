package com.muthukumar.augur.feature.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.design.AppIcon
import dev.tint.Tint

/** How much is left of the other apps while a letter is held. */
private const val OTHERS = .2f

/**
 * What there is before anything is typed: the people he wrote to lately and every app A–Z, side by side in one grid
 * on the wallpaper. Along the letters at the edge, the apps of the one under his finger stay lit and the rest dim.
 */
@Composable
internal fun Browse(
    apps: List<AppEntry>,
    people: List<ShortcutEntry>?,
    waiting: Map<String, List<Note>>,
    lastOpened: Map<String, Long>?,
    now: Long,
    icons: SearchIcons,
    onApp: (AppEntry, Rect?) -> Unit,
    onHold: (AppEntry, Rect?) -> Unit,
    onPerson: (ShortcutEntry, Rect?) -> Unit,
) {
    val grid = rememberLazyGridState()
    val az = remember(apps) { AzList(apps) }
    val before = if (people == null || people.isNotEmpty()) 1 else 0
    val here by remember(az, before) { derivedStateOf { az.letterAt(grid.firstVisibleItemIndex - before) } }
    val pointed = remember { mutableStateOf<Int?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    HideKeyboardOnDrag(grid.interactionSource)
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            GridCells.Fixed(COLUMNS), Modifier.fillMaxSize(), grid,
            contentPadding = PaddingValues(start = 10.dp, end = LETTERS_WIDTH, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (before > 0) item(key = "people", span = { GridItemSpan(maxLineSpan) }) { People(people, icons, onPerson) }
            itemsIndexed(az.apps, key = { _, app -> "app:${app.key}" }, contentType = { _, _ -> "app" }) { i, app ->
                val last = lastOpened?.get(app.pkg)
                AppCell(app, waiting, if (last == null) 0f else dust(last, now), dim = pointed.value.let { it != null && it != az.letterAt(i) }, icons, onApp, onHold)
            }
        }
        if (az.letters.size > 1) LetterColumn(
            az.letters, here, pointed,
            onStart = { keyboard?.hide() },
            onLetter = { grid.requestScrollToItem(before + az.starts[it]) },
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

/** Up to [COLUMNS] people, over the first apps. Their places are there before they are, so the apps don't move. */
@Composable
private fun People(people: List<ShortcutEntry>?, icons: SearchIcons, onPerson: (ShortcutEntry, Rect?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        for (i in 0 until COLUMNS) {
            val person = people?.getOrNull(i)
            if (person != null) {
                val bounds = remember { Bounds() }
                Cell(person.label, { onPerson(person, bounds.now()) }, Modifier.weight(1f), words = "${person.label}, ${person.appLabel}") {
                    AppIcon(person.key, CELL_ICON, bounds.track) { icons.shortcut(person, it) }
                }
            } else if (people == null) {
                Cell("", {}, Modifier.weight(1f).clearAndSetSemantics { contentDescription = "Loading people lately" }) {
                    Box(Modifier.size(CELL_ICON).clip(CircleShape).background(Tint.colors.surface3))
                }
            } else Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun AppCell(app: AppEntry, waiting: Map<String, List<Note>>, dust: Float, dim: Boolean, icons: SearchIcons, onApp: (AppEntry, Rect?) -> Unit, onHold: (AppEntry, Rect?) -> Unit) {
    val bounds = remember { Bounds() }
    val motion = Tint.motion
    val shade by animateFloatAsState(dust, motion.page(), label = "dust")
    val there by animateFloatAsState(if (dim) OTHERS else 1f, motion.page(), label = "there")
    Cell(
        app.label, { onApp(app, bounds.now()) }, Modifier.graphicsLayer { alpha = there },
        color = lerp(Tint.colors.ink, Tint.colors.ink2, shade), onLongClick = { onHold(app, bounds.now()) },
    ) { AppFace(app, CELL_ICON, waiting, icons, bounds, dust = shade) }
}
