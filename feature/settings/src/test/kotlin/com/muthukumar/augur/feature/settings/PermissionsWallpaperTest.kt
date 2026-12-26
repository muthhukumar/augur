package com.muthukumar.augur.feature.settings

import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.design.HomeTextChoice
import com.muthukumar.augur.core.design.HomeTone
import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionsWallpaperTest {
    private fun allOn(
        usageAccess: Boolean = true,
        activityRecognition: Boolean = true,
        preciseLocation: Boolean = true,
        notificationAccess: Boolean = true,
        defaultHome: Boolean = true,
        lockService: Boolean = true,
        dndAccess: Boolean = true,
        writeSettings: Boolean = true,
        calendar: Boolean = true,
        contacts: Boolean = true,
        callLog: Boolean = true,
        phone: Boolean = true,
    ) = PermissionState(
        usageAccess, activityRecognition, preciseLocation, notificationAccess, defaultHome,
        lockService, dndAccess, writeSettings, calendar, contacts, callLog, phone,
    )

    // ---------------------------------------------------------------- permissionWords

    @Test fun `all permissions on is said as all eleven`() {
        assertEquals("All 11 are on", permissionWords(allOn()))
    }

    @Test fun `a needed permission off is counted as needed`() {
        assertEquals("1 that Augur needs is off", permissionWords(allOn(usageAccess = false)))
        assertEquals(
            "4 that Augur needs are off",
            permissionWords(allOn(usageAccess = false, defaultHome = false, preciseLocation = false, activityRecognition = false)),
        )
    }

    @Test fun `optional permissions off only reduce the count on`() {
        assertEquals("5 of 11 on", permissionWords(PermissionState(true, true, true, true, true)))
        assertEquals("9 of 11 on", permissionWords(allOn(calendar = false, contacts = false)))
    }

    @Test fun `needed permissions are reported before optional ones`() {
        assertEquals("1 that Augur needs is off", permissionWords(allOn(activityRecognition = false, calendar = false, contacts = false)))
        assertEquals("2 that Augur needs are off", permissionWords(allOn(defaultHome = false, preciseLocation = false, lockService = false)))
        assertEquals("8 of 11 on", permissionWords(allOn(notificationAccess = false, calendar = false, contacts = false)))
    }

    // ---------------------------------------------------------------- toneWords

    @Test fun `chosen light or dark text says it was your choice`() {
        assertEquals(
            "You chose light text. The shade behind the bottom of home is 40% strong.",
            toneWords(HomeTextChoice.LIGHT, supportsDark = false, tone = HomeTone(lightText = true, scrimAlpha = 0.4f)),
        )
        assertEquals(
            "You chose dark text. The shade behind the bottom of home is 55% strong.",
            toneWords(HomeTextChoice.DARK, supportsDark = true, tone = HomeTone(lightText = false, scrimAlpha = 0.55f)),
        )
    }

    @Test fun `auto with unknown colours follows the system theme`() {
        assertEquals(
            "Android didn't share this wallpaper's colours, so home follows the system theme: light text. The shade behind the bottom of home is 40% strong.",
            toneWords(HomeTextChoice.AUTO, supportsDark = null, tone = HomeTone(lightText = true, scrimAlpha = 0.4f)),
        )
        assertEquals(
            "Android didn't share this wallpaper's colours, so home follows the system theme: dark text. The shade behind the bottom of home is 80% strong.",
            toneWords(HomeTextChoice.AUTO, supportsDark = null, tone = HomeTone(lightText = false, scrimAlpha = 0.8f)),
        )
    }

    @Test fun `auto reads the wallpaper's lightness`() {
        assertEquals(
            "This wallpaper is light, so home uses dark text. The shade behind the bottom of home is 80% strong.",
            toneWords(HomeTextChoice.AUTO, supportsDark = true, tone = HomeTone(lightText = false, scrimAlpha = 0.8f)),
        )
        assertEquals(
            "This wallpaper is dark, so home uses light text. The shade behind the bottom of home is 40% strong.",
            toneWords(HomeTextChoice.AUTO, supportsDark = false, tone = HomeTone(lightText = true, scrimAlpha = 0.4f)),
        )
    }
}
