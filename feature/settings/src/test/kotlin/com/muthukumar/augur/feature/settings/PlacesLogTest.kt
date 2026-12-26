package com.muthukumar.augur.feature.settings

import android.content.ComponentName
import android.os.Process
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LaunchWithContext
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PlacesLogTest {
    private val zone = ZoneId.of("UTC")
    private val at = { y: Int, m: Int, d: Int, h: Int, min: Int -> LocalDateTime.of(y, m, d, h, min).toInstant(ZoneOffset.UTC).toEpochMilli() }

    private fun place(id: Long, name: String?, visits: Int, bssids: List<String> = emptyList()) =
        Place(id, name, bssids, centroidLat = null, centroidLng = null, radiusM = 0f, visitCount = visits)

    private fun meta(pkg: String, label: String, excluded: List<Long> = emptyList(), installedTs: Long = 0, slot: Int? = null) =
        AppMeta(pkg, label, installedTs, slot, excluded)

    private fun app(pkg: String, label: String) =
        AppEntry(pkg, label, ComponentName(pkg, "$pkg.Main"), Process.myUserHandle(), 0)

    private fun launch(
        source: LaunchSource = LaunchSource.DOCK,
        placeId: Long? = null,
        motion: Motion = Motion.UNKNOWN,
        headphones: Boolean = false,
        charging: Boolean = false,
        prevPkg: String? = null,
    ) = LaunchWithContext(
        launchId = 7, ts = 1000, pkg = "com.example", source = source, screenOnId = 1, placeId = placeId, motion = motion,
        headphones = headphones, charging = charging, screenOnHourOfWeek = 0, contextTs = 0, prevPkg = prevPkg,
    )

    // ---------------------------------------------------------------- placeRows

    @Test fun `places are ordered by visits and marked here only when it is the current place`() {
        val rows = placeRows(
            listOf(place(1, "Gym", 4), place(2, "Home", 30), place(3, "Work", 12)),
            meta = emptyList(), apps = emptyList(), here = 3,
        )
        assertEquals(listOf("Home", "Work", "Gym"), rows.map { it.place.name })
        assertEquals(listOf(false, true, false), rows.map { it.here })
        assertTrue(placeRows(emptyList(), emptyList(), emptyList(), here = 1).isEmpty())
    }

    @Test fun `two places with the same name stay two rows`() {
        val rows = placeRows(listOf(place(1, "Home", 5), place(2, "Home", 9)), emptyList(), emptyList(), here = null)
        assertEquals(listOf(2L, 1L), rows.map { it.place.id })
        assertEquals(listOf(false, false), rows.map { it.here })
    }

    @Test fun `blocked apps belong to their places and are sorted by name`() {
        val places = listOf(place(1, "Home", 10), place(2, "Work", 8))
        val meta = listOf(
            meta("com.maps", "Maps", excluded = listOf(1)),
            meta("com.browser", "browser", excluded = listOf(1, 2)),
            meta("com.slack", "Slack", excluded = listOf(2)),
            meta("com.unblocked", "Notes"),
        )
        val apps = listOf(app("com.maps", "Maps"), app("com.unblocked", "Notes"))
        val rows = placeRows(places, meta, apps, here = null)
        assertEquals(listOf("browser", "Maps"), rows[0].blocked.map { it.label })
        assertEquals(listOf("browser", "Slack"), rows[1].blocked.map { it.label })
        assertEquals(listOf("com.browser", "com.maps"), rows[0].blocked.map { it.pkg })
        assertNull(rows[0].blocked.first().app)
        assertEquals("Maps", rows[0].blocked.last().app?.label)
        assertFalse(rows[0].blocked.last().app == null)
    }

    @Test fun `an installed app's current name wins over the stored name`() {
        val meta = listOf(meta("com.maps", "Old Maps", excluded = listOf(1)))
        val apps = listOf(app("com.maps", "Maps"))
        val row = placeRows(listOf(place(1, "Home", 3)), meta, apps, here = null).single()
        assertEquals("Maps", row.blocked.single().label)
        assertEquals("Maps", row.blocked.single().app?.label)
    }

    // ---------------------------------------------------------------- launchWords

    @Test fun `a launch names its source and only what was known`() {
        assertEquals(
            "From the dock · first after the screen came on",
            launchWords(launch(), place = { "place $it" }, app = { "app $it" }),
        )
        assertEquals(
            "From the suggested apps · at place 42 · walking · headphones on · charging · after app com.maps",
            launchWords(
                launch(source = LaunchSource.PREDICTION_ROW, placeId = 42, motion = Motion.WALKING, headphones = true, charging = true, prevPkg = "com.maps"),
                place = { "place $it" }, app = { "app $it" },
            ),
        )
    }

    @Test fun `every launch source has its own words`() {
        val expected = mapOf(
            LaunchSource.DOCK to "From the dock",
            LaunchSource.PREDICTION_ROW to "From the suggested apps",
            LaunchSource.SEARCH to "From search",
            LaunchSource.APP_LIST to "From the app list",
            LaunchSource.WIDGET to "From a widget",
            LaunchSource.NOTIFICATION to "From a notification",
            LaunchSource.ONGOING to "Back to what was going on",
            LaunchSource.OTHER to "From outside home",
            LaunchSource.CLIP to "From home",
            LaunchSource.PEEK to "From home",
        )
        expected.forEach { (source, words) ->
            val line = launchWords(launch(source = source), place = { it.toString() }, app = { it })
            assertEquals(words, line.substringBefore(" · "))
        }
        assertEquals(LaunchSource.entries.toSet(), expected.keys)
    }

    @Test fun `motion is left out when it is unknown and lowercased otherwise`() {
        val expected = mapOf(
            Motion.STILL to "still",
            Motion.WALKING to "walking",
            Motion.RUNNING to "running",
            Motion.BICYCLE to "cycling",
            Motion.VEHICLE to "in a vehicle",
        )
        expected.forEach { (motion, words) ->
            assertEquals("From the dock · $words · first after the screen came on", launchWords(launch(motion = motion), { "?" }, { "?" }))
        }
        assertFalse(launchWords(launch(motion = Motion.UNKNOWN), { "?" }, { "?" }).contains("known"))
    }

    // ---------------------------------------------------------------- gapWords

    @Test fun `a closed gap on one day shows the two times`() {
        val gap = LogGap(start = at(2026, 1, 15, 9, 10), end = at(2026, 1, 15, 11, 45))
        assertEquals("09:10 to 11:45", gapWords(gap, now = at(2026, 1, 15, 15, 0), zone = zone))
    }

    @Test fun `a gap across days names the day it started`() {
        val gap = LogGap(start = at(2026, 1, 14, 23, 10), end = at(2026, 1, 15, 1, 5))
        assertEquals("Wed 14 Jan, 23:10 to 01:05", gapWords(gap, now = at(2026, 1, 15, 15, 0), zone = zone))
        val older = LogGap(start = at(2026, 1, 12, 23, 10), end = at(2026, 1, 13, 1, 5))
        assertEquals("Mon 12 Jan, 23:10 to Tue 13 Jan, 01:05", gapWords(older, now = at(2026, 1, 15, 15, 0), zone = zone))
    }

    @Test fun `a gap still open says from when`() {
        assertEquals("From 14:31", gapWords(LogGap(at(2026, 1, 15, 14, 31), end = null), now = at(2026, 1, 15, 15, 0), zone = zone))
        assertEquals(
            "From Wed 14 Jan, 14:31",
            gapWords(LogGap(at(2026, 1, 14, 14, 31), end = null), now = at(2026, 1, 15, 15, 0), zone = zone),
        )
    }
}
