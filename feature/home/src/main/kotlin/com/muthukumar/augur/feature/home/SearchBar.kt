package com.muthukumar.augur.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.context.TileSuggestion
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.glass
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.core.design.wellColor
import com.muthukumar.augur.feature.search.icon
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint

/** The way into search, with the actions you are likely to want now at its end. It lies in the glass, or is a piece of glass of its own when it is [alone] at the top. */
@Composable
internal fun SearchBar(actions: List<TileSuggestion>, states: Map<Tile, TileState>, touch: HomeTouch, modifier: Modifier = Modifier, alone: Boolean = false) {
    val c = Tint.colors
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    Row(
        modifier.fillMaxWidth().then(bounds.modifier)
            .holdable(onTap = touch::search, onHold = { haptics.longPress(); touch.hold(Held.Part(HomeZone.SEARCH, bounds.value)) })
            .testTag("searchBar")
            .then(if (alone) Modifier.glass(CircleShape) else Modifier.clip(CircleShape).background(wellColor()))
            .heightIn(min = 48.dp)
            .padding(start = 17.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(Icons.Search, tint = c.ink, size = 18.dp)
        Hint(Modifier.weight(1f).padding(start = 9.dp))
        for (a in actions) ActionButton(a, states[a.tile], touch)
    }
}

/** What the bar is for, in as many words as fit beside the actions. */
@Composable
private fun Hint(modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val style = Tint.type.body
    BoxWithConstraints(modifier) {
        val fits = measurer.measure(HINT, style, softWrap = false).size.width <= constraints.maxWidth
        Text(if (fits) HINT else "Search", style = style, color = Tint.colors.ink, maxLines = 1)
    }
}

private const val HINT = "Search or do"

@Composable
private fun ActionButton(a: TileSuggestion, state: TileState?, touch: HomeTouch) {
    val c = Tint.colors
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    val on = state?.on == true
    Box(
        bounds.modifier.size(38.dp)
            .holdable(onTap = { touch.use(a.tile, bounds.value) }, onHold = { haptics.longPress(); touch.hold(Held.Action(a, bounds.value)) })
            .semantics {
                contentDescription = a.tile.label
                state?.on?.let { stateDescription = if (it) "On" else "Off" }
            }
            .testTag("action:${a.tile.id}")
            .clip(CircleShape).background(if (on) c.ink else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) { Icon(a.tile.icon(), tint = if (on) c.bg else c.ink, size = 18.dp) }
}
