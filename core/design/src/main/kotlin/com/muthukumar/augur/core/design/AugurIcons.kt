package com.muthukumar.augur.core.design

import dev.tint.TintIcon

private fun c(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 -${2 * r} 0z"

/** Augur's own icons, on Tint's 24 unit grid. */
object AugurIcons {
    val Flashlight = TintIcon("flashlight", "M7.5 3.5h9v3l-2.5 3.5v9.5a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V10L7.5 6.5z", "M7.5 6.5h9M12 12.5v2.5")
    val Moon = TintIcon("moon", "M19.5 14.2A8 8 0 0 1 9.8 4.5a8 8 0 1 0 9.7 9.7z")
    val Bubble = TintIcon("bubble", c(12f, 12f, 8f), "M7.8 10.5a4.6 4.6 0 0 1 2.7-2.7")
    val Hole = TintIcon("hole", c(12f, 12f, 4.6f), "M7.600 10.700C4.500 12 2.700 13.500 3 14.500c.5 1.500 5.300 1.100 10.300-.6s8.200-4.200 7.700-5.700c-.3-1-2.300-1.200-5.200-.6")
    val Cat = TintIcon("cat", "M5 5l4 3.300a8.500 8.500 0 0 1 6 0L19 5v7.500a7 7 0 0 1-14 0z", "M9.300 12v.7M14.700 12v.7")
    val Battery = TintIcon("battery", "M5.5 8h11A1.5 1.5 0 0 1 18 9.5v5a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 4 14.5v-5A1.5 1.5 0 0 1 5.5 8z", "M20.5 11v2M7 11v2M10 11v2")
    val Timer = TintIcon("timer", c(12f, 13.5f, 7f), "M12 13.5V9.5M9.5 3.5h5M12 3.5v3")
    val Alarm = TintIcon("alarm", c(12f, 13f, 6.8f), "M12 9.5V13l2.3 1.7M4 6.5l3-2.5M20 6.5l-3-2.5")
    val Music = TintIcon("music", c(7.5f, 17.5f, 2.5f), c(16.5f, 15.5f, 2.5f), "M10 17.5V6l9-2v11.5")
    val Previous = TintIcon("previous", "M17.5 6.5v11L9.500 12z", "M6.5 6.5v11")
    val Next = TintIcon("next", "M6.5 6.5v11l8-5.5z", "M17.5 6.5v11")
    val Bluetooth = TintIcon("bluetooth", "m7 8 10 8-5 4.5v-17L17 8 7 16")
    val Globe = TintIcon("globe", c(12f, 12f, 8.5f), "M3.5 12h17M12 3.5c2.5 2.3 3.7 5.2 3.7 8.5s-1.2 6.2-3.7 8.5c-2.5-2.3-3.7-5.2-3.7-8.5s1.2-6.2 3.7-8.5z")
    val Rotate = TintIcon("rotate", "M8.5 4h7a1.5 1.5 0 0 1 1.5 1.5v13a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 0 1 7 18.5v-13A1.5 1.5 0 0 1 8.5 4z", "M3.5 8.5V6A2.5 2.5 0 0 1 4.5 4M20.5 15.5V18a2.5 2.5 0 0 1-1 2")
    val Sun = TintIcon("sun", c(12f, 12f, 3.8f), "M12 3v2M12 19v2M3 12h2M19 12h2M5.7 5.7 7 7M17 17l1.3 1.3M18.3 5.7 17 7M7 17l-1.3 1.3")
    val Place = TintIcon("place", "M12 20.5c4-4.3 6-7.5 6-10.2a6 6 0 1 0-12 0c0 2.7 2 5.9 6 10.2z", c(12f, 10.2f, 2.2f))
    val PlaceOff = TintIcon("placeoff", "M8 5.7a6 6 0 0 1 10 4.6c0 1.3-.5 2.8-1.4 4.5M14.8 17.3c-.8 1-1.7 2.1-2.8 3.2-4-4.3-6-7.5-6-10.2 0-.700.1-1.300.3-1.9", "M4 4l16 16")
    val Image = TintIcon("image", "M5.5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18V6a1.5 1.5 0 0 1 1.5-1.5z", c(9f, 9.5f, 1.6f), "m4.5 17.5 4.5-4 3 2.5 3.5-3.5 4 4")
    val Dock = TintIcon("dock", "M5.5 4h13A1.5 1.5 0 0 1 20 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5v-13A1.5 1.5 0 0 1 5.5 4z", "M8 16h.01M12 16h.01M16 16h.01")
    val Gear = TintIcon("gear", c(12f, 12f, 3f), "M12 3.5v2.3M12 18.2v2.3M3.5 12h2.3M18.2 12h2.3M6 6l1.6 1.6M16.4 16.4 18 18M18 6l-1.6 1.6M7.6 16.4 6 18")
    val Widget = TintIcon("widget", "M5.5 4.5h5v5h-6V5.5a1 1 0 0 1 1-1zM13.5 4.5h5a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-5zM4.5 12.5h6v7h-5a1 1 0 0 1-1-1z")
    val Call = TintIcon("call", "M6.5 4h3l1.5 4-2 1.5a11 11 0 0 0 5.5 5.5l1.5-2 4 1.5v3a2 2 0 0 1-2 2A14 14 0 0 1 4.5 6a2 2 0 0 1 2-2z")
    val Calculator = TintIcon("calculator", "M7 3.5h10A1.5 1.5 0 0 1 18.5 5v14a1.5 1.5 0 0 1-1.5 1.5H7A1.5 1.5 0 0 1 5.5 19V5A1.5 1.5 0 0 1 7 3.5z", "M9 7.5h6M9 12h.01M12 12h.01M15 12h.01M9 16h.01M12 16h.01M15 16h.01")
    val Return = TintIcon("return", "M19 6v5a2.5 2.5 0 0 1-2.5 2.5H5M9 9.5l-4 4 4 4")
    val Up = TintIcon("up", "M12 19.5v-15M6 10.5l6-6 6 6")
    val Down = TintIcon("down", "M12 4.5v15M6 13.5l6 6 6-6")
    val Label = TintIcon("label", "M5 7V5h14v2M12 5v14M9 19h6")
    val Navigate = TintIcon("navigate", "M12 3.5 18.5 20 12 16.5 5.5 20z")
    val Walk = TintIcon("walk", c(13f, 4.8f, 1.5f), "M12.5 8.5 10 14l3 2 .5 4.5M10 14l-2.5 6M12.5 8.5 9 10.5 8 13.5M12.5 8.5l1.5 3 3 1")
    val Database = TintIcon("database", "M12 4c4 0 7 1.1 7 2.7s-3 2.8-7 2.8-7-1.2-7-2.8S8 4 12 4z", "M5 6.7v10.6C5 18.9 8 20 12 20s7-1.1 7-2.7V6.7M5 12c0 1.6 3 2.8 7 2.8s7-1.2 7-2.8")
}
