package com.muthukumar.augur.feature.search

import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm")

internal fun LocalTime.words(): String = format(HOUR_MINUTE)

/** "9 h 20 min", "1 min 30 s". */
internal fun Duration.words(): String = listOf(toHours() to "h", toMinutesPart().toLong() to "min", toSecondsPart().toLong() to "s")
    .filter { it.first > 0 }.joinToString(" ") { (n, unit) -> "$n $unit" }

/** "Tomorrow 07:00". */
internal fun Ask.Alarm.time(): String = "${if (tomorrow) "Tomorrow" else "Today"} ${LocalTime.of(hour, minute).words()}"

/** "07:3_" while the minutes are still being typed. */
internal fun Ask.AlarmDraft.time(): String = "${hour.toString().padStart(2, '0')}:${minute.padEnd(2, '_')}"

/** What still has to be typed to make the alarm complete. */
internal val Ask.AlarmDraft.missing: String
    get() = if (minute.isEmpty()) "Type the minutes (two digits)" else "One more digit for the minutes"

/** The one-line name under a built-in action's icon in the Do row. */
internal val Tile.shortName: String
    get() = when (this) {
        Tile.FLASHLIGHT -> "Torch"
        Tile.LOCK -> "Lock"
        Tile.DND -> "DND"
        Tile.TIMER -> "Timer"
        Tile.ALARM -> "Alarm"
        Tile.NOW_PLAYING -> "Playing"
        Tile.CALENDAR -> "Event"
        Tile.WIFI -> "Wi-Fi"
        Tile.BLUETOOTH -> "Bluetooth"
        Tile.INTERNET -> "Internet"
        Tile.ROTATION -> "Rotate"
        Tile.BRIGHTNESS -> "Brightness"
        Tile.CAPTURE -> "Capture"
    }

/** How a built-in action is right now, or what it does when it has no state of its own. */
internal fun TileState.words(): String {
    need?.let { return it.title }
    detail?.let { return if (tile == Tile.NOW_PLAYING && on == false) "Paused: $it" else it }
    on?.let { return if (it) "On" else "Off" }
    return when (tile) {
        Tile.LOCK -> "Turns the screen off"
        Tile.TIMER -> "Choose how long"
        Tile.ALARM -> "Open your alarms"
        Tile.WIFI -> "Choose a network"
        Tile.BLUETOOTH -> "Devices and pairing"
        Tile.INTERNET -> "Wi-Fi and mobile data"
        Tile.CAPTURE -> "Choose a notes app"
        else -> "Not read yet"
    }
}
