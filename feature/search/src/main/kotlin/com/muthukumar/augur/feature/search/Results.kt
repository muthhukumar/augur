package com.muthukumar.augur.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Ground
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable
import java.math.BigDecimal
import java.time.LocalTime

private val FIRST_MARK = 56.dp
private val EDGE = 24.dp
private val INNER = 7.dp

/**
 * What was found, stacked up from the field: the best one right above it, close to the thumb, in a card of its own
 * colour, which Return acts on; over it the other apps side by side, and everything else as rows. [late] is true once
 * his own apps have answered: what they found then slides in, while a new letter changes everything at once.
 */
@Composable
internal fun Results(
    query: String,
    lines: List<Line>,
    late: Boolean,
    list: LazyListState,
    tiles: Map<Tile, TileState>,
    waiting: Map<String, List<Note>>,
    icons: SearchIcons,
    copied: BigDecimal?,
    topIcon: Bounds,
    onAct: (SearchResult, Rect?) -> Unit,
    onReach: (Reach, String) -> Unit,
    onHold: (AppEntry, Rect?) -> Unit,
) {
    val nothing = lines.isNotEmpty() && lines.all { it is Line.One && (it.result is SearchResult.Web || it.result is SearchResult.Store) }
    val motion = Tint.motion
    HideKeyboardOnDrag(list.interactionSource)
    LazyColumn(
        Modifier.fillMaxSize(), list,
        contentPadding = PaddingValues(horizontal = Tint.spacing.page, vertical = 6.dp),
        reverseLayout = true, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom),
    ) {
        itemsIndexed(lines, key = { _, line -> line.key }, contentType = { i, line -> if (line is Line.Apps) 2 else if (i == 0) 0 else 1 }) { i, line ->
            val top = if (i == lines.lastIndex) EDGE else INNER
            val bottom = if (i == 0) EDGE else INNER
            val answer = line is Line.One && (line.result is SearchResult.Found || line.result is SearchResult.Locked)
            val place = Modifier.animateItem(fadeInSpec = if (answer) motion.page() else null, placementSpec = if (late) motion.page() else null, fadeOutSpec = null).fillMaxWidth()
            val shape = RoundedCornerShape(top, top, bottom, bottom)
            when (line) {
                is Line.Apps -> Row(place.clip(shape).background(Tint.colors.surface).padding(horizontal = 6.dp, vertical = 5.dp)) {
                    for (app in line.apps) key(app.key) {
                        val bounds = remember { Bounds() }
                        Cell(app.label, { onAct(app, bounds.now()) }, Modifier.weight(1f), onLongClick = { onHold(app.app, bounds.now()) }) { AppFace(app.app, CELL_ICON, waiting, icons, bounds) }
                    }
                    if (line.apps.size < COLUMNS) Spacer(Modifier.weight((COLUMNS - line.apps.size).toFloat()))
                }
                is Line.One -> {
                    val bounds = if (i == 0) topIcon else remember { Bounds() }
                    val look = look(line.result, tiles, copied)
                    val ground = if (i == 0) groundOf(line.result, icons) else null
                    Row(
                        place.pressable(
                            scale = .98f,
                            onLongClick = (line.result as? SearchResult.App)?.let { { onHold(it.app, bounds.now()) } },
                        ) { onAct(line.result, bounds.now()) }
                            .then(tagOf(line.result)?.let { Modifier.testTag(it) } ?: Modifier)
                            .clip(shape).background(ground?.color ?: Tint.colors.surface)
                            .then(
                                if (ground != null) Modifier.heightIn(min = 92.dp).padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)
                                else Modifier.heightIn(min = 58.dp).padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                            ),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
                    ) {
                        if (ground != null) {
                            FirstWords(look, ground, Modifier.weight(1f))
                            Reachable(line.result, look.title, ground.ink, onReach)
                            Mark(line.result, look, FIRST_MARK, waiting, icons, bounds)
                        } else {
                            val c = Tint.colors
                            Mark(line.result, look, ROW_ICON, waiting, icons, bounds)
                            Column(Modifier.weight(1f)) {
                                Text(highlight(look.title, look.bold, c.ink), style = Tint.type.rowStrong, color = if (look.bold.isEmpty()) c.ink else c.ink2, maxLines = 2)
                                if (look.detail != null) Text(look.detail, style = Tint.type.caption, color = c.ink2, maxLines = 2)
                            }
                            Reachable(line.result, look.title, c.ink2, onReach)
                        }
                    }
                }
            }
        }
        if (nothing) item(key = "nothing") {
            Text(
                "Nothing on this phone matches “$query”.", color = Tint.colors.ink2,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** One line of the stack: a result, or up to [COLUMNS] apps side by side. */
internal sealed interface Line {
    val key: String

    class One(val result: SearchResult) : Line { override val key get() = result.key }
    class Apps(val apps: List<SearchResult.App>, n: Int) : Line { override val key = "apps:$n" }
}

/** [results] in lines. Several apps after the first result stand together, where the best of them was. */
internal fun lines(results: List<SearchResult>): List<Line> {
    val apps = results.drop(1).filterIsInstance<SearchResult.App>()
    if (apps.size < 2) return results.map(Line::One)
    val best = results.indexOf(apps.first())
    val before = results.take(best).map(Line::One)
    return before + apps.chunked(COLUMNS).mapIndexed { n, some -> Line.Apps(some, n) } + results.drop(best).filter { it !is SearchResult.App }.map(Line::One)
}

private fun tagOf(result: SearchResult): String? = when (result) {
    is SearchResult.Found -> "found:${result.app.pkg}:${result.find.id}"
    is SearchResult.Locked -> "locked:${result.app.pkg}"
    else -> null
}

/** The best result in large: a number that was worked out largest of all. */
@Composable
private fun FirstWords(look: Look, ground: Ground, modifier: Modifier) = Column(modifier) {
    if (look.over != null) Text(look.over, Modifier.padding(bottom = 2.dp), Tint.type.label, ground.ink2, maxLines = 1)
    if (look.large) BasicText(
        look.title, style = Tint.type.bigNumber.copy(color = ground.ink), maxLines = 2,
        autoSize = TextAutoSize.StepBased(minFontSize = Tint.type.row.fontSize, maxFontSize = Tint.type.bigNumber.fontSize),
    )
    else Text(look.title, style = Tint.type.sectionTitle, color = ground.ink, maxLines = 2)
    val says = look.act ?: look.detail
    if (says != null) Text(says, Modifier.padding(top = 3.dp).semantics { liveRegion = LiveRegionMode.Polite }, Tint.type.caption, ground.ink2, maxLines = 2)
}

/** Someone found can be called and written to; the card does one, this button the other. */
@Composable
private fun Reachable(result: SearchResult, name: String, ink: Color, onReach: (Reach, String) -> Unit) {
    val (how, number) = reachable(result) ?: return
    val other = if (how == Reach.CALL) Reach.MESSAGE else Reach.CALL
    IconButton(other.icon, "${other.verb} $name", { onReach(other, number) }, tint = ink)
}

/** The best one stands on its own colour, like the first thing on home. */
@Composable
private fun groundOf(result: SearchResult, icons: SearchIcons): Ground {
    val hue = when (result) {
        is SearchResult.App -> rememberAppHue(result.app.key) { icons.app(result.app, it) }
        is SearchResult.Shortcut -> rememberAppHue(result.shortcut.key) { icons.shortcut(result.shortcut, it) }
        is SearchResult.Person -> hueOf(result.contact.name)
        is SearchResult.Do -> result.ask.hue
        is SearchResult.Draft -> result.ask.hue
        is SearchResult.Found -> rememberAppHue(result.app.key) { icons.app(result.app, it) }
        is SearchResult.Locked -> rememberAppHue(result.app.key) { icons.app(result.app, it) }
        else -> null
    }
    val c = Tint.colors
    return hue?.let(Grounds::deep) ?: if (c.isDark) Grounds.quiet() else Ground(c.ink, c.bg, c.bg.copy(alpha = .72f))
}

private val Ask.hue: Float
    get() = when (this) {
        is Ask.Alarm, is Ask.AlarmDraft, is Ask.Timer -> 75f
        is Ask.Sum -> 250f
        is Ask.Number -> 150f
        is Ask.Person -> 265f
    }

/**
 * The words and the picture of a result. [act] says what a tap or Return does where the detail doesn't, for the first
 * one. [over] stands above a [large] title: what the number is.
 */
private class Look(
    val title: String, val bold: List<Int>, val detail: String?, val icon: TintIcon? = null, val on: Boolean = false,
    val act: String? = null, val over: String? = null, val large: Boolean = false,
)

private fun look(result: SearchResult, tiles: Map<Tile, TileState>, copied: BigDecimal?): Look = when (result) {
    is SearchResult.App -> Look(result.label, result.match.indices, null, act = "Open")
    is SearchResult.Shortcut -> Look(result.label, result.match.indices, if (result.shortcut.person) result.shortcut.appLabel else "In ${result.shortcut.appLabel}")
    is SearchResult.Action -> (tiles[result.tile] ?: TileState(result.tile)).let { s ->
        val turns = if (s.on != null && s.need == null) "${s.words()}. ${s.verb()}" else null
        Look(result.label, result.match.indices, s.words(), result.tile.icon(), on = s.on == true, act = turns)
    }
    is SearchResult.Page -> Look(result.label, result.match.indices, "Settings", result.page.icon)
    is SearchResult.Person -> Look(result.label, result.match.indices, result.contact.number, act = "${result.how.verb} ${result.contact.number}")
    is SearchResult.Do -> look(result.ask, copied)
    is SearchResult.Draft -> look(result.ask, copied)
    is SearchResult.Found -> Look(result.find.title, emptyList(), result.find.detail)
    is SearchResult.Locked -> Look("Look in ${result.app.label}", emptyList(), "It’s locked. Your finger opens it")
    is SearchResult.AllowContacts -> Look(
        result.person?.let { "Find ${it.name.titleCased()} in your contacts" } ?: "Search your contacts too", emptyList(),
        "Allow it once. They stay on this phone", Icons.User,
    )
    is SearchResult.Web -> Look("Look up “${result.text}”", emptyList(), "On the web", AugurIcons.Globe)
    is SearchResult.Store -> Look("Find “${result.text}”", emptyList(), "In the Play Store", Icons.Bag)
}

/** An alarm, a timer, a sum or a number to call, with the part that matters large. */
private fun look(ask: Ask, copied: BigDecimal?): Look = when (ask) {
    is Ask.Alarm -> Look(ask.time(), emptyList(), "Set it, in ${ask.wait.words()}", AugurIcons.Alarm, over = "Alarm", large = true)
    is Ask.AlarmDraft -> Look(ask.time(), emptyList(), ask.missing, AugurIcons.Alarm, over = "Alarm", large = true)
    is Ask.Timer -> Look(ask.length.words(), emptyList(), "Start it, ends at ${LocalTime.now().plus(ask.length).words()}", AugurIcons.Timer, over = "Timer", large = true)
    is Ask.Sum -> (copied == ask.value).let { done ->
        Look(written(ask.value), emptyList(), if (done) "Copied" else "Copy it", if (done) Icons.Check else AugurIcons.Calculator, over = ask.typed.replace('*', '×').replace('/', '÷'), large = true)
    }
    is Ask.Number -> Look(ask.number, emptyList(), if (ask.how == Reach.MESSAGE) "Opens a new message" else "Opens the dialler", ask.how.icon)
    is Ask.Person -> Look(ask.name.titleCased(), emptyList(), null, Icons.User)
}

private fun TileState.verb(): String = when {
    need != null -> "Allow"
    tile == Tile.NOW_PLAYING -> if (on == true) "Pause it" else "Play it"
    else -> if (on == true) "Turn it off" else "Turn it on"
}

private val Reach.verb get() = if (this == Reach.CALL) "Call" else "Message"
private val Reach.icon get() = if (this == Reach.CALL) AugurIcons.Call else Icons.Chat

/** What a result is: the app's icon, somebody's face, or what kind of thing it is. */
@Composable
private fun Mark(result: SearchResult, look: Look, size: Dp, waiting: Map<String, List<Note>>, icons: SearchIcons, bounds: Bounds) {
    when (result) {
        is SearchResult.App -> AppFace(result.app, size, waiting, icons, bounds)
        is SearchResult.Found -> AppIcon(result.app.key, size, bounds.track) { icons.app(result.app, it) }
        is SearchResult.Locked -> AppIcon(result.app.key, size, bounds.track) { icons.app(result.app, it) }
        is SearchResult.Shortcut -> AppIcon(result.shortcut.key, size, bounds.track) { icons.shortcut(result.shortcut, it) }
        is SearchResult.Person -> ContactFace(result.contact, icons, size)
        else -> {
            val c = Tint.colors
            Box(Modifier.size(size).clip(CircleShape).background(if (look.on) c.accent else c.ink.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
                look.icon?.let { Icon(it, tint = if (look.on) c.onAccent else c.ink, size = size * .5f) }
            }
        }
    }
}

private fun String.titleCased(): String = split(' ').joinToString(" ") { it.replaceFirstChar(Char::titlecase) }

/** Someone found can be called and written to; the row does one, its button the other. */
private fun reachable(result: SearchResult): Pair<Reach, String>? = when (result) {
    is SearchResult.Person -> result.how to result.contact.number
    is SearchResult.Do -> (result.ask as? Ask.Number)?.let { it.how to it.number }
    else -> null
}

/** The letters at [bold] stand out from the rest of [text]. */
private fun highlight(text: String, bold: List<Int>, strong: Color): AnnotatedString = buildAnnotatedString {
    val matched = bold.toHashSet()
    text.forEachIndexed { i, ch ->
        if (i in matched) withStyle(SpanStyle(color = strong, fontWeight = FontWeight.Bold)) { append(ch) } else append(ch)
    }
}
