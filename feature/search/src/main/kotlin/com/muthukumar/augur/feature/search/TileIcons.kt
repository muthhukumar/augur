package com.muthukumar.augur.feature.search

import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.design.AugurIcons
import dev.tint.Icons
import dev.tint.TintIcon

fun Tile.icon(): TintIcon = when (this) {
    Tile.FLASHLIGHT -> AugurIcons.Flashlight
    Tile.LOCK -> Icons.Lock
    Tile.DND -> AugurIcons.Moon
    Tile.TIMER -> AugurIcons.Timer
    Tile.ALARM -> AugurIcons.Alarm
    Tile.NOW_PLAYING -> AugurIcons.Music
    Tile.CALENDAR -> Icons.Calendar
    Tile.WIFI -> Icons.Wifi
    Tile.BLUETOOTH -> AugurIcons.Bluetooth
    Tile.INTERNET -> AugurIcons.Globe
    Tile.ROTATION -> AugurIcons.Rotate
    Tile.BRIGHTNESS -> AugurIcons.Sun
    Tile.CAPTURE -> Icons.Pen
}
