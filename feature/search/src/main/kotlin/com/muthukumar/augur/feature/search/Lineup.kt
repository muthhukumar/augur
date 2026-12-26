package com.muthukumar.augur.feature.search

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AppSign
import com.muthukumar.augur.core.design.Disc
import com.muthukumar.augur.core.design.faded
import com.muthukumar.augur.core.design.glassDisc
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.Tint
import dev.tint.pressable

private val ASKED_DISC = 44.dp
private val ASKED_SIGN = 20.dp
private const val ASKED_NOTHING = .33f

/**
 * The apps search asked: one disc per app, in their order, between the results and the field. A locked app only
 * offers a ring; the colour and quiet states come with Tint's motion, never a spinner.
 */
@Composable
internal fun Lineup(asked: List<Asked>, icons: SearchIcons, onTap: (Asked, Bounds) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Tint.spacing.page, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (a in asked) key(a.app.key) {
            val bounds = remember { Bounds() }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                LineupApp(a, icons, bounds) { onTap(a, bounds) }
            }
        }
    }
}

@Composable
private fun LineupApp(asked: Asked, icons: SearchIcons, bounds: Bounds, onClick: () -> Unit) {
    val c = Tint.colors
    val motion = Tint.motion
    val hue = rememberAppHue(asked.app.key) { icons.app(asked.app, it) }
    val palette = hue?.let(c::hue)
    val disc = Disc.of(hue, c.isDark)
    val finds = asked.finds
    val found = !finds.isNullOrEmpty()
    val nothing = !asked.locked && finds != null && finds.isEmpty()
    val hi by animateColorAsState(if (found) disc.hi else disc.hi.copy(alpha = 0f), motion.page(), label = "askedHi")
    val low by animateColorAsState(if (found) disc.low else disc.low.copy(alpha = 0f), motion.page(), label = "askedLow")
    val ink by animateColorAsState(
        when {
            found -> disc.ink
            asked.locked -> palette?.accent ?: c.ink2
            else -> c.ink3
        },
        motion.page(), label = "askedInk",
    )
    val ring by animateColorAsState(
        if (asked.locked) palette?.accent ?: c.ink2 else c.ink.copy(alpha = 0f),
        motion.page(), label = "askedRing",
    )
    val alpha by animateFloatAsState(if (nothing) ASKED_NOTHING else 1f, motion.page(), label = "askedAlpha")
    Box(
        Modifier.size(ASKED_DISC)
            .pressable(scale = .9f, onClick = onClick)
            .then(bounds.track)
            .semantics(mergeDescendants = true) { contentDescription = words(asked) }
            .testTag("asked:${asked.app.pkg}")
            .drawBehind {
                if (hi.alpha > 0f) glassDisc(hi, low, size.minDimension / 2)
                if (ring.alpha > 0f) {
                    val stroke = 2.dp.toPx()
                    drawCircle(ring, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.graphicsLayer { this.alpha = alpha }, contentAlignment = Alignment.Center) {
            AppSign(
                asked.app.key, ASKED_SIGN, ink,
                load = { icons.sign(asked.app, it) },
            ) {
                AppIcon(asked.app.key, ASKED_SIGN, Modifier.faded(if (found) 0f else .8f)) { icons.app(asked.app, it) }
            }
        }
    }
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
