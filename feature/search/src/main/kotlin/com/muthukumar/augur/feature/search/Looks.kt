package com.muthukumar.augur.feature.search

import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.design.AugurIcons
import dev.tint.Icons
import dev.tint.TintIcon
import java.math.BigDecimal
import java.time.LocalTime

/** The words of a result, and its sign when it has no picture. [act] says what a tap or Return does where [detail] doesn't, for the first one. */
internal data class Look(val title: String, val detail: String?, val icon: TintIcon? = null, val on: Boolean = false, val act: String? = null)

internal fun look(result: SearchResult, tiles: Map<Tile, TileState>, copied: BigDecimal?): Look = when (result) {
    is SearchResult.App -> Look(result.label, null, act = "Open")
    is SearchResult.Shortcut -> Look(result.label, if (result.shortcut.person) result.shortcut.appLabel else "In ${result.shortcut.appLabel}")
    is SearchResult.Action -> (tiles[result.tile] ?: TileState(result.tile)).let { s ->
        Look(result.label, s.words(), result.tile.icon(), on = s.on == true, act = if (s.on != null && s.need == null) "${s.words()}. ${s.verb()}" else null)
    }
    is SearchResult.Page -> Look(result.label, "Settings", result.page.icon)
    is SearchResult.Person -> Look(result.label, result.contact.number, act = "${result.how.verb} ${result.contact.number}")
    is SearchResult.Do -> look(result.ask, copied)
    is SearchResult.Draft -> look(result.ask, copied)
    is SearchResult.Found -> Look(result.find.title, result.find.detail)
    is SearchResult.Locked -> Look("Look in ${result.app.label}", "Your finger opens it")
    is SearchResult.AllowContacts -> Look(result.person?.let { "Find ${it.name.titleCased()} in your contacts" } ?: "Search your contacts too", "They stay on this phone", Icons.User)
    is SearchResult.Web -> Look("Look up “${result.text}”", "On the web", AugurIcons.Globe)
    is SearchResult.Store -> Look("Find “${result.text}”", "In the Play Store", Icons.Bag)
}

/** An alarm, a timer, a sum or a number to call. */
private fun look(ask: Ask, copied: BigDecimal?): Look = when (ask) {
    is Ask.Alarm -> Look(ask.time(), "Alarm in ${ask.wait.words()}", AugurIcons.Alarm)
    is Ask.AlarmDraft -> Look(ask.time(), ask.missing, AugurIcons.Alarm)
    is Ask.Timer -> Look(ask.length.words(), "Timer, ends at ${LocalTime.now().plus(ask.length).words()}", AugurIcons.Timer)
    is Ask.Sum -> (copied == ask.value).let { done ->
        Look(written(ask.value), if (done) "Copied" else "${ask.typed.replace('*', '×').replace('/', '÷')}. Tap to copy it", if (done) Icons.Check else AugurIcons.Calculator)
    }
    is Ask.Number -> Look(ask.number, if (ask.how == Reach.MESSAGE) "Opens a new message" else "Opens the dialler", ask.how.icon)
    is Ask.Person -> Look(ask.name.titleCased(), null, Icons.User)
}

private fun TileState.verb(): String = when {
    need != null -> "Allow"
    tile == Tile.NOW_PLAYING -> if (on == true) "Pause it" else "Play it"
    else -> if (on == true) "Turn it off" else "Turn it on"
}

internal val Reach.verb get() = if (this == Reach.CALL) "Call" else "Message"
internal val Reach.icon get() = if (this == Reach.CALL) AugurIcons.Call else Icons.Chat

private fun String.titleCased(): String = split(' ').joinToString(" ") { it.replaceFirstChar(Char::titlecase) }

/** Someone found can be called and written to; the row does one, its button the other. */
internal fun reachable(result: SearchResult): Pair<Reach, String>? = when (result) {
    is SearchResult.Person -> result.how to result.contact.number
    is SearchResult.Do -> (result.ask as? Ask.Number)?.let { it.how to it.number }
    else -> null
}

