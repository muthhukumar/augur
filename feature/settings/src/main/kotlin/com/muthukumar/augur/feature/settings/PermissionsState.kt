package com.muthukumar.augur.feature.settings

import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.design.AugurIcons
import dev.tint.Icons
import dev.tint.TintIcon

/** Everything Augur can be allowed: what it is for, and what stops working without it. */
enum class Grant(val title: String, val icon: TintIcon, val hue: Float, val use: String, val without: String, val needed: Boolean = false) {
    USAGE("Usage access", Icons.Chart, 265f, "Reads which apps you open and when. Everything Augur learns comes from this.", "it can't suggest anything.", needed = true),
    HOME("Home app", Icons.Home, 200f, "Shows when you go home, and sees what you open from there.", "it learns only from what you open elsewhere.", needed = true),
    LOCATION("Precise location", AugurIcons.Place, 150f, "Tells places apart by their Wi-Fi or position, only while home is on screen.", "where you are can't count.", needed = true),
    ACTIVITY("Physical activity", AugurIcons.Walk, 35f, "Knows whether you're still, walking or in a vehicle.", "the log can't say how you were moving.", needed = true),
    NOTIFICATIONS("Notifications", Icons.Bell, 85f, "Shows counts and words on home, what's going on, and music with its controls. Kept: which app played music and when. Never the words or the song.", "home shows no counts, no music and nothing that's going on."),
    CALENDAR("Calendar", Icons.Calendar, 25f, "Shows your next event on home. Only when events start and end is logged, never their titles.", "home can't show your next event."),
    CONTACTS("Contacts", Icons.User, 320f, "Lets you call and write to people from search. Contacts are never stored.", "search finds no people to call."),
    CALLS("Calls", AugurIcons.Call, 120f, "Lets home show who you usually talk to about now, and call them with one tap. Calls are read when needed, never stored.", "the people you chose stay in your order, and a tap only opens the dialler."),
    LOCK("Screen lock", Icons.Lock, 230f, "Locks the screen when you double-tap home. It reads nothing on screen.", "double-tap and the Lock screen action do nothing."),
    DND("Do Not Disturb", AugurIcons.Moon, 290f, "Lets the Do Not Disturb action switch it on and off.", "that action only opens this permission."),
    SYSTEM_SETTINGS("System settings", Icons.Sliders, 60f, "Lets the Auto-rotate and Brightness actions change them.", "those two actions only open this permission."),
}

internal fun PermissionState.has(grant: Grant): Boolean = when (grant) {
    Grant.USAGE -> usageAccess
    Grant.HOME -> defaultHome
    Grant.LOCATION -> preciseLocation
    Grant.ACTIVITY -> activityRecognition
    Grant.NOTIFICATIONS -> notificationAccess
    Grant.CALENDAR -> calendar
    Grant.CONTACTS -> contacts
    Grant.CALLS -> callLog && phone
    Grant.LOCK -> lockService
    Grant.DND -> dndAccess
    Grant.SYSTEM_SETTINGS -> writeSettings
}

/** The ones that are off, those Augur needs first. */
internal fun PermissionState.off(): List<Grant> = Grant.entries.filter { !has(it) }
internal fun PermissionState.on(): List<Grant> = Grant.entries.filter { has(it) }

/** "2 needed ones are off", for the way in from the first page. */
internal fun permissionWords(p: PermissionState): String {
    val off = p.off()
    val needed = off.count { it.needed }
    return when {
        off.isEmpty() -> "All ${Grant.entries.size} are on"
        needed > 0 -> "$needed that Augur needs ${if (needed == 1) "is" else "are"} off"
        else -> "${p.on().size} of ${Grant.entries.size} on"
    }
}
