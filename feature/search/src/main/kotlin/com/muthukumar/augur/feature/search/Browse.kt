package com.muthukumar.augur.feature.search

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileNeed
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Label
import dev.tint.Icon
import dev.tint.SkeletonLine
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable

/** What there is before anything is typed: people, the built-in actions, every app, and the letters to jump to. */
@Composable
internal fun Browse(
    apps: List<AppEntry>,
    people: List<ShortcutEntry>?,
    tiles: Map<Tile, TileState>,
    waiting: Map<String, List<Note>>,
    lastOpened: Map<String, Long>?,
    now: Long,
    icons: SearchIcons,
    onApp: (AppEntry, Rect?) -> Unit,
    onHold: (AppEntry, Rect?) -> Unit,
    onPerson: (ShortcutEntry, Rect?) -> Unit,
    onTile: (Tile) -> Unit,
) {
    val list = rememberLazyListState()
    val az = remember(apps) { AzList(apps) }
    // Everything above the first app: people (or their place while they load), the actions, and the heading.
    val hasPeople = people == null || people.isNotEmpty()
    val before = if (hasPeople) 3 else 2
    val here by remember(az, before) { derivedStateOf { az.appLetterAt(list.firstVisibleItemIndex - before) } }
    val keyboard = LocalSoftwareKeyboardController.current
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), list,
            contentPadding = PaddingValues(start = Tint.spacing.page, end = LETTERS_WIDTH, bottom = 12.dp),
        ) {
            if (hasPeople) item(key = "people") { People(people, icons, onPerson) }
            item(key = "actions") { Actions(tiles, onTile) }
            item(key = "apps") { Label("All apps", detail = az.apps.size.toString()) }
            itemsIndexed(az.apps, key = { _, app -> "app:${app.key}" }) { i, app ->
                val last = lastOpened?.get(app.pkg)
                AppRow(
                    app, first = i == 0, last = i == az.apps.lastIndex, waiting,
                    dust = if (last == null) 0f else dust(last, now), icons, onApp, onHold,
                )
            }
        }
        if (az.letters.size > 1) LetterColumn(
            az.letters, here,
            onStart = { keyboard?.hide() },
            onLetter = { list.requestScrollToItem(before + az.appStarts[it]) },
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

@Composable
private fun People(people: List<ShortcutEntry>?, icons: SearchIcons, onPerson: (ShortcutEntry, Rect?) -> Unit) {
    // Two caption lines: every slot has the same height, loaded or still loading, so app rows don't move.
    val caption = with(LocalDensity.current) { Tint.type.caption.lineHeight.toDp() * 2 }
    val slot = 52.dp + 6.dp + caption + 8.dp
    Column {
        Label("People lately")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (people == null) {
                repeat(PEOPLE) {
                    Column(
                        Modifier.weight(1f).heightIn(min = slot).padding(vertical = 4.dp)
                            .clearAndSetSemantics { contentDescription = "Loading people lately" },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Tint.colors.surface3))
                        Column(
                            Modifier.height(caption),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SkeletonLine(Modifier.align(Alignment.CenterHorizontally), width = .62f, height = 9.dp)
                            SkeletonLine(Modifier.align(Alignment.CenterHorizontally), width = .38f, height = 9.dp)
                        }
                    }
                }
            } else {
                people.forEach { person ->
                    val bounds = remember { Bounds() }
                    Column(
                        Modifier.weight(1f).heightIn(min = slot).pressable { onPerson(person, bounds.now()) }
                            .semantics(mergeDescendants = true) { contentDescription = "${person.label}, ${person.appLabel}" }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppIcon(person.key, 52.dp, bounds.track) { icons.shortcut(person, it) }
                        Text(
                            person.label, Modifier.heightIn(min = caption), style = Tint.type.caption,
                            maxLines = 2, align = TextAlign.Center,
                        )
                    }
                }
                repeat(PEOPLE - people.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Actions(tiles: Map<Tile, TileState>, onTile: (Tile) -> Unit) {
    val states = remember(tiles) {
        Tile.entries.map { it to (tiles[it] ?: TileState(it)) }
            .filter { it.second.need != TileNeed.NO_FLASH }
            .sortedBy { it.second.need != null }
    }
    Column {
        Label("Do")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // On a narrow screen four tiles fill the row so only a sliver of the next icon hints at the scroll.
            val min = if (maxWidth < 300.dp) 60.dp else 56.dp
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(end = 4.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                states.forEach { (tile, state) -> DoTile(tile, state, min, onTile) }
            }
        }
    }
}

@Composable
private fun DoTile(tile: Tile, state: TileState, minWidth: Dp, onTile: (Tile) -> Unit) {
    val c = Tint.colors
    val on = state.on == true
    val back by animateColorAsState(if (on) c.accent else c.surface2, label = "do")
    val ink = if (on) c.onAccent else c.ink
    Column(
        Modifier.widthIn(min = minWidth)
            .pressable(onLongClick = {}, onClick = { onTile(tile) })
            .semantics(mergeDescendants = true) { contentDescription = "${tile.label}, ${state.words()}" }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(back), contentAlignment = Alignment.Center) {
            Icon(tile.icon(), tint = ink, size = 22.dp)
        }
        Text(tile.shortName, style = Tint.type.label, color = if (on) c.ink else c.ink2, maxLines = 1)
    }
}

@Composable
private fun AppRow(
    app: AppEntry, first: Boolean, last: Boolean,
    waiting: Map<String, List<Note>>, dust: Float, icons: SearchIcons, onApp: (AppEntry, Rect?) -> Unit, onHold: (AppEntry, Rect?) -> Unit,
) {
    val bounds = remember { Bounds() }
    val c = Tint.colors
    val shade by animateFloatAsState(dust, Tint.motion.page(), label = "dust")
    Row(
        Modifier.padding(top = if (first) 0.dp else 3.dp).fillMaxWidth()
            .pressable(scale = .98f, onLongClick = { onHold(app, bounds.now()) }) { onApp(app, bounds.now()) }
            .clip(stackShape(first, last)).background(c.surface)
            .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AppFace(app, waiting, icons, bounds, dust = shade)
        Text(app.label, Modifier.weight(1f), Tint.type.row, color = lerp(c.ink, c.ink2, shade))
    }
}

/** Home gives up to this many people; fewer keep the same places. */
private const val PEOPLE = 4
