package com.muthukumar.augur.feature.search

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileNeed
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.faded
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.Icon
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable

private val PAD_HEIGHT = 54.dp
private val PAD_SHAPE = RoundedCornerShape(17.dp)
private val PAD_GAP = 8.dp
private val PAD_ICON = 30.dp

/**
 * One line of pads on the field, always in the same place, so nothing above it moves when he starts to type. Before
 * that it holds what Augur can do; then the apps search asks ([asked], null until they are known), side by side in
 * their order. Without any, it goes.
 */
@Composable
internal fun Shelf(typing: Boolean, asked: List<Asked>?, tiles: Map<Tile, TileState>, icons: SearchIcons, onTile: (Tile) -> Unit, onAsked: (Asked, Bounds) -> Unit) {
    if (typing && asked != null && asked.isEmpty()) return
    Crossfade(typing, Modifier.fillMaxWidth().padding(top = 6.dp).height(PAD_HEIGHT), Tint.motion.page(), label = "shelf") { apps ->
        if (!apps) Actions(tiles, onTile)
        else Row(Modifier.fillMaxWidth().padding(horizontal = Tint.spacing.page), horizontalArrangement = Arrangement.spacedBy(PAD_GAP)) {
            for (a in asked.orEmpty()) key(a.app.key) {
                val bounds = remember { Bounds() }
                AskedPad(a, icons, bounds, Modifier.weight(1f)) { onAsked(a, bounds) }
            }
        }
    }
}

/** Everything Augur can do, the ones that still need a permission last. A pad is lit while its thing is on. */
@Composable
private fun Actions(tiles: Map<Tile, TileState>, onTile: (Tile) -> Unit) {
    val states = remember(tiles) {
        Tile.entries.map { it to (tiles[it] ?: TileState(it)) }.filter { it.second.need != TileNeed.NO_FLASH }.sortedBy { it.second.need != null }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Tint.spacing.page),
        horizontalArrangement = Arrangement.spacedBy(PAD_GAP),
    ) {
        for ((tile, state) in states) key(tile) { ActionPad(tile, state, onTile) }
    }
}

@Composable
private fun ActionPad(tile: Tile, state: TileState, onTile: (Tile) -> Unit) {
    val c = Tint.colors
    val on = state.on == true
    val ground by animateColorAsState(if (on) c.accent else c.surface2, Tint.motion.page(), label = "action")
    val ink = if (on) c.onAccent else c.ink
    Column(
        Modifier.height(PAD_HEIGHT).widthIn(min = 66.dp)
            .pressable(scale = .95f, onLongClick = {}, onClick = { onTile(tile) })
            .semantics(mergeDescendants = true) { contentDescription = "${tile.label}, ${state.words()}" }
            .clip(PAD_SHAPE).background(ground).padding(horizontal = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Icon(tile.icon(), tint = ink, size = 20.dp)
        Text(tile.shortName, style = Tint.type.label, color = if (on) c.onAccent else c.ink2, maxLines = 1)
    }
}

/** One app search asked: it lights up in its colour when it has found something and stays dark when it hasn't. A locked one is an outline, which his finger opens. */
@Composable
private fun AskedPad(asked: Asked, icons: SearchIcons, bounds: Bounds, modifier: Modifier, onClick: () -> Unit) {
    val c = Tint.colors
    val hue = rememberAppHue(asked.app.key) { icons.app(asked.app, it) }
    val found = !asked.finds.isNullOrEmpty()
    val lit = if (hue == null) c.line2 else Grounds.deep(hue).color
    val ground by animateColorAsState(if (found) lit else if (asked.locked) c.surface.copy(alpha = 0f) else c.surface, Tint.motion.page(), label = "asked")
    val faded by animateFloatAsState(if (found || asked.locked) 0f else .75f, Tint.motion.page(), label = "faded")
    Box(
        modifier.height(PAD_HEIGHT).pressable(scale = .95f, onClick = onClick).then(bounds.track)
            .semantics(mergeDescendants = true) { contentDescription = words(asked) }
            .testTag("asked:${asked.app.pkg}")
            .clip(PAD_SHAPE).background(ground)
            .then(if (asked.locked) Modifier.border(2.dp, hue?.let { c.hue(it).accent } ?: c.ink3, PAD_SHAPE) else Modifier),
        contentAlignment = Alignment.Center,
    ) { AppIcon(asked.app.key, PAD_ICON, Modifier.faded(faded)) { icons.app(asked.app, it) } }
}

/** What TalkBack hears for one app in the lineup. */
private fun words(asked: Asked): String {
    val label = asked.app.label
    if (asked.locked) return "$label, locked"
    return when (val finds = asked.finds) {
        null -> "$label, looking"
        else -> if (finds.isEmpty()) "$label, nothing" else "$label, ${finds.size} found"
    }
}
