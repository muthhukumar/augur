package com.muthukumar.augur.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AppSign
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.HueMark
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable
import java.math.BigDecimal
import java.time.LocalTime

/** What was found, upwards from the field: the best one first, in a card of its own that Return acts on. */
@Composable
internal fun Results(
    query: String,
    results: List<SearchResult>,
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
    val nothing = results.isNotEmpty() && results.all { it is SearchResult.Web || it is SearchResult.Store }
    LazyColumn(
        Modifier.fillMaxSize(), list, reverseLayout = true,
        contentPadding = PaddingValues(horizontal = Tint.spacing.page, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom),
    ) {
        itemsIndexed(results, key = { _, r -> r.key }, contentType = { i, _ -> i == 0 }) { i, result ->
            val bounds = if (i == 0) topIcon else remember { Bounds() }
            val shape = if (i == 0) Tint.shapes.group else stackShape(first = i == results.lastIndex, last = i == 1)
            val look = look(result, tiles)
            val tag = when (result) {
                is SearchResult.Found -> "found:${result.app.pkg}:${result.find.id}"
                is SearchResult.Locked -> "locked:${result.app.pkg}"
                else -> null
            }
            Column(
                // The rows are drawn upwards, so the space under the second one parts it from the first.
                Modifier.padding(bottom = if (i == 1) 5.dp else 0.dp).fillMaxWidth()
                    .pressable(
                        scale = .98f,
                        onLongClick = (result as? SearchResult.App)?.let { { onHold(it.app, bounds.now()) } },
                    ) { onAct(result, bounds.now()) }
                    .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                    .clip(shape).background(cardColor(result, top = i == 0, icons))
                    .padding(horizontal = 14.dp),
            ) {
                val ask = when (result) {
                    is SearchResult.Do -> result.ask
                    is SearchResult.Draft -> result.ask
                    else -> null
                }
                if (ask != null && ask !is Ask.Number) DoCard(ask, copied)
                else ResultRow(result, look, top = i == 0, waiting, icons, bounds, onReach)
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

/** The first result is drawn in its own colour, the rest stay quiet. */
@Composable
private fun cardColor(result: SearchResult, top: Boolean, icons: SearchIcons): Color {
    val c = Tint.colors
    if (!top) return c.surface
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
    return hue?.let { c.hue(it).surface } ?: c.surface2
}

private val Ask.hue: Float
    get() = when (this) {
        is Ask.Alarm, is Ask.AlarmDraft, is Ask.Timer -> 75f
        is Ask.Sum -> 250f
        is Ask.Number -> 150f
        is Ask.Person -> 265f
    }

/** The words and the picture of a result; [verb] is what Return does with it. */
private class Look(val title: String, val bold: List<Int>, val detail: String, val verb: String, val icon: TintIcon? = null, val on: Boolean = false)

private fun look(result: SearchResult, tiles: Map<Tile, TileState>): Look = when (result) {
    is SearchResult.App -> Look(result.label, result.match.indices, "App", "Open")
    is SearchResult.Shortcut -> Look(result.label, result.match.indices, if (result.shortcut.person) result.shortcut.appLabel else "In ${result.shortcut.appLabel}", "Open")
    is SearchResult.Action -> (tiles[result.tile] ?: TileState(result.tile)).let { s ->
        Look(result.label, result.match.indices, s.words(), s.verb(), result.tile.icon(), on = s.on == true)
    }
    is SearchResult.Page -> Look(result.label, result.match.indices, "Settings", "Open", result.page.icon)
    is SearchResult.Person -> Look(result.label, result.match.indices, result.contact.number, result.how.verb)
    is SearchResult.Do -> (result.ask as? Ask.Number).let { number ->
        Look(number?.number.orEmpty(), emptyList(), if (number?.how == Reach.MESSAGE) "Opens a new message" else "Opens the dialler", number?.how?.verb.orEmpty(), number?.how?.icon)
    }
    is SearchResult.Draft -> Look(result.ask.time(), emptyList(), result.ask.missing, "")
    is SearchResult.Found -> Look(result.find.title, emptyList(), result.find.detail, "Open")
    is SearchResult.Locked -> Look("Look in ${result.app.label}", emptyList(), "It’s locked. Your finger opens it", "Look in")
    is SearchResult.AllowContacts -> Look(
        result.person?.let { "Find ${it.name.titleCased()} in your contacts" } ?: "Looking for a person?", emptyList(),
        "Allow contacts to ${if (result.person?.how == Reach.MESSAGE) "write to" else "call"} people by name. They stay on this phone and Augur stores none of them.",
        "Allow", Icons.User,
    )
    is SearchResult.Web -> Look("Look up “${result.text}”", emptyList(), "On the web", "Look up", AugurIcons.Globe)
    is SearchResult.Store -> Look("Find “${result.text}”", emptyList(), "In the Play Store", "Find", Icons.Bag)
}

private fun TileState.verb(): String = when {
    need != null -> "Allow"
    tile == Tile.NOW_PLAYING && on != null -> if (on == true) "Pause" else "Play"
    on != null -> if (on == true) "Turn off" else "Turn on"
    tile == Tile.LOCK -> "Lock"
    else -> "Open"
}

private val Reach.verb get() = if (this == Reach.CALL) "Call" else "Message"
private val Reach.icon get() = if (this == Reach.CALL) AugurIcons.Call else Icons.Chat

@Composable
private fun ResultRow(
    result: SearchResult, look: Look, top: Boolean, waiting: Map<String, List<Note>>, icons: SearchIcons, bounds: Bounds, onReach: (Reach, String) -> Unit,
) {
    val c = Tint.colors
    // Beside the words, unless a small screen needs the whole width for them.
    val beside = LocalWindowInfo.current.containerDpSize.width >= 340.dp
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (top) 72.dp else Tint.spacing.row).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (result) {
            is SearchResult.App -> AppFace(result.app, waiting, icons, bounds)
            is SearchResult.Shortcut -> AppIcon(result.shortcut.key, ICON, bounds.track) { icons.shortcut(result.shortcut, it) }
            is SearchResult.Person -> ContactFace(result.contact, icons)
            else -> look.icon?.let { Mark(it, look.on, top) }
        }
        Column(Modifier.weight(1f)) {
            Text(
                highlight(look.title, look.bold, c.ink), style = if (top) Tint.type.barTitle else Tint.type.row,
                color = if (look.bold.isEmpty()) c.ink else c.ink2,
            )
            val reach = reachable(result)
            if (reach != null) {
                val (how, number) = reach
                val other = if (how == Reach.CALL) Reach.MESSAGE else Reach.CALL
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(look.detail, Modifier.weight(1f), Tint.type.caption, c.ink2)
                    IconButton(other.icon, "${other.verb} ${look.title}", { onReach(other, number) }, tint = c.ink2)
                }
            } else {
                Text(look.detail, style = Tint.type.caption, color = c.ink2)
            }
            if (top && !beside) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                ReturnKey(look.verb)
            }
        }
        if (result is SearchResult.Found) FoundSign(result.app, icons)
        if (top && beside) ReturnKey(look.verb)
    }
}

/** The app that found it, at the end of its find. */
@Composable
private fun FoundSign(app: AppEntry, icons: SearchIcons) {
    AppSign(app.key, 24.dp, Tint.colors.ink2, load = { icons.sign(app, it) }) {
        AppIcon(app.key, 24.dp) { icons.app(app, it) }
    }
}

private fun String.titleCased(): String = split(' ').joinToString(" ") { it.replaceFirstChar(Char::titlecase) }

/** Someone found can be called and written to; the row does one, its button the other. */
private fun reachable(result: SearchResult): Pair<Reach, String>? = when (result) {
    is SearchResult.Person -> result.how to result.contact.number
    is SearchResult.Do -> (result.ask as? Ask.Number)?.let { it.how to it.number }
    else -> null
}

/** A round chip with an icon: filled while what it stands for is on. */
@Composable
private fun Mark(icon: TintIcon, on: Boolean, top: Boolean) {
    val c = Tint.colors
    val quiet = if (top) c.surface3 else c.surface2
    Box(Modifier.size(ICON).clip(CircleShape).background(if (on) c.accent else quiet), contentAlignment = Alignment.Center) {
        Icon(icon, tint = if (on) c.onAccent else c.ink, size = 20.dp)
    }
}

/** The Return key and what it does: only the first result has it. */
@Composable
private fun ReturnKey(verb: String) {
    val c = Tint.colors
    Row(
        Modifier.clip(Tint.shapes.button).background(c.ink.copy(alpha = .1f)).padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(AugurIcons.Return, size = 15.dp)
        Text(verb, style = Tint.type.label, maxLines = 1)
    }
}

/** An alarm, a timer or a sum, with the part that matters large. */
@Composable
private fun DoCard(ask: Ask, copied: BigDecimal?) {
    val p = Tint.colors.hue(ask.hue)
    val look = when (ask) {
        is Ask.Alarm -> DoLook(AugurIcons.Alarm, "Alarm", ask.time(), "in ${ask.wait.words()}", "Set")
        is Ask.AlarmDraft -> DoLook(AugurIcons.Alarm, "Alarm", ask.time(), ask.missing, null)
        is Ask.Timer -> DoLook(AugurIcons.Timer, "Timer", ask.length.words(), "ends at ${LocalTime.now().plus(ask.length).words()}", "Start")
        is Ask.Sum -> DoLook(
            AugurIcons.Calculator, ask.typed.replace('*', '×').replace('/', '÷'), written(ask.value),
            if (copied == ask.value) "Copied" else null, "Copy",
        )
        is Ask.Number, is Ask.Person -> return
    }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HueMark(ask.hue, look.icon, size = 30.dp)
            Text(look.name, Modifier.weight(1f), Tint.type.caption, p.ink2, maxLines = 2)
            if (look.detail == "Copied") Icon(Icons.Check, tint = p.accent, size = 18.dp)
            look.verb?.let { ReturnKey(it) }
        }
        BasicText(
            look.large, Modifier.padding(horizontal = 2.dp), Tint.type.bigNumber.copy(color = p.ink), maxLines = 2,
            autoSize = TextAutoSize.StepBased(minFontSize = Tint.type.row.fontSize, maxFontSize = Tint.type.bigNumber.fontSize),
        )
        Text(
            look.detail ?: "Return copies it", Modifier.padding(horizontal = 2.dp).semantics { liveRegion = LiveRegionMode.Polite }, Tint.type.row, p.ink2,
        )
    }
}

private data class DoLook(val icon: TintIcon, val name: String, val large: String, val detail: String?, val verb: String?)

/** The letters at [bold] stand out from the rest of [text]. */
private fun highlight(text: String, bold: List<Int>, strong: Color): AnnotatedString = buildAnnotatedString {
    val matched = bold.toHashSet()
    text.forEachIndexed { i, ch ->
        if (i in matched) withStyle(SpanStyle(color = strong, fontWeight = FontWeight.Bold)) { append(ch) } else append(ch)
    }
}
