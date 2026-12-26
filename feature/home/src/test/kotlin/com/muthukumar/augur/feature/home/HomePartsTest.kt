package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.Music
import com.muthukumar.augur.core.context.Playback
import com.muthukumar.augur.core.context.Position
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.AugurTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class HomePartsTest {
    @get:Rule val compose = createComposeRule()

    private fun at(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun suggestions(row: () -> LiveRow?, touch: HomeTouch = FakeTouch(), visit: () -> Int = { 0 }) = compose.setContent {
        AugurTheme { Suggestions(row(), HomeLayout.DEFAULT, visit(), 9, { 0 }, null, canCarry = true, touch) }
    }

    // ------------------------------------------------------------ the suggested apps

    @Test fun `an app that stands out gets the biggest tile`() {
        suggestions({ row("a", "b", "c", "d", "e", "f", "g", "h", first = .5) })
        assertTrue(at("tile:a").height > at("tile:b").height * 1.8f)
        assertTrue(at("tile:b").width > at("tile:c").width * 1.8f)
    }

    @Test fun `when none does, the first four share the room`() {
        suggestions({ row("a", "b", "c", "d", "e", "f", "g", "h", first = .2) })
        assertEquals(1, listOf("a", "b", "c", "d").map { at("tile:$it").size }.distinct().size)
    }

    @Test fun `coming home shows the tiles in their new places at once`() {
        var row by mutableStateOf(row("a", "b", "c", "d", "e", "f", "g", "h"))
        var visit by mutableStateOf(0)
        compose.mainClock.autoAdvance = false
        suggestions({ row }, visit = { visit })
        compose.mainClock.advanceTimeByFrame()
        val first = at("tile:a")
        compose.runOnUiThread { row = row("b", "a", "c", "d", "e", "f", "g", "h"); visit = 1; Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(first, at("tile:b"))
    }

    // ------------------------------------------------------------ holding and carrying

    @Test fun `a tap opens, a hold shows the card, and a hold that moves carries the app`() {
        val touch = FakeTouch()
        suggestions({ row("a", "b", "c", "d", "e", "f", "g", "h") }, touch)
        compose.onNodeWithTag("tile:a").performTouchInput { click() }
        compose.onNodeWithTag("tile:b").performTouchInput { longClick() }
        assertEquals(listOf("open a", "hold"), touch.did)
        assertEquals("b", (touch.held as Held.App).entry!!.key)
        compose.onNodeWithTag("tile:c").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(120f, 120f))
            moveBy(Offset(20f, 20f))
            up()
        }
        assertEquals(listOf("open a", "hold", "hold", "carry", "land"), touch.did)
    }

    @Test fun `an app that leaves the screen while it is carried is not dropped`() {
        var shown by mutableStateOf(true)
        val touch = FakeTouch()
        suggestions({ if (shown) row("a") else row("b") }, touch)
        compose.onNodeWithTag("tile:a").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(120f, 120f))
        }
        shown = false
        compose.waitForIdle()
        assertEquals(listOf("hold", "carry", "cancel"), touch.did)
    }

    // ------------------------------------------------------------ the now line

    private class FakeNow : NowTouch {
        val gone = mutableListOf<Now>()
        val did = mutableListOf<String>()
        override suspend fun icon(app: AppEntry, px: Int) = null
        override fun open(now: Now) = Unit
        override fun dismiss(now: Now) { gone += now }
        override fun name(place: Now.NamePlace, name: String) = Unit
        override fun play(now: Now) { did += "play" }
        override fun skip(ahead: Boolean) { did += if (ahead) "next" else "previous" }
        override fun seek(ms: Long) { did += "seek ${ms / 1000}" }
    }

    @Test fun `swiping the now line away brings the next thing in, on the screen`() {
        val touch = FakeNow()
        var things by mutableStateOf(listOf(Now.Said("First"), Now.Said("Second")))
        compose.setContent { AugurTheme { Box(Modifier.fillMaxWidth()) { NowLine(things, touch) } } }
        compose.onNodeWithTag("now:First").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf(Now.Said("First")), touch.gone)
        things = things.drop(1)
        compose.waitForIdle()
        assertTrue(at("now:Second").left in 0f..50f)
    }

    @Test fun `a short swipe leaves the now line where it was`() {
        val touch = FakeNow()
        compose.setContent { AugurTheme { Box(Modifier.fillMaxWidth()) { NowLine(listOf(Now.Said("First")), touch) } } }
        val left = at("now:First").left
        compose.onNodeWithTag("now:First").performTouchInput { down(center); repeat(5) { moveBy(Offset(-12f, 0f), 120) }; advanceEventTime(300); up() }
        compose.waitForIdle()
        assertEquals(emptyList<Now>(), touch.gone)
        assertEquals(left, at("now:First").left, 1f)
    }

    @Test fun `a mark beside the now line comes forward when tapped`() {
        compose.setContent { AugurTheme { NowLine(listOf(Now.Said("First"), Now.Settling), FakeNow()) } }
        compose.onNodeWithText("First").assertExists()
        compose.onNodeWithTag("mark:settling").performTouchInput { click() }
        compose.onNodeWithText("Suggestions settle in this week").assertExists()
    }

    // ------------------------------------------------------------ the music

    private fun song(playing: Boolean = true) = Now.Playing(
        Music(
            Playback("music", playing, "Vaa Vaathi", "G. V. Prakash Kumar", null, lengthMs = 200_000, Position(50_000, 0, 0f), hasPrevious = true, hasNext = true, seeks = true),
            startedTs = 1, stoppedTs = if (playing) null else 2,
        ),
        app("music", "YouTube Music"),
    )

    @Test fun `the music card pauses, changes the song and moves through it`() {
        val touch = FakeNow()
        compose.setContent { AugurTheme { MusicCard(song(), touch) } }
        compose.onNodeWithTag("play").performTouchInput { click() }
        compose.onNodeWithContentDescription("Next song").performTouchInput { click() }
        compose.onNodeWithTag("song").performTouchInput { click(Offset(width * .75f, centerY)) }
        compose.onNodeWithText("0:50").assertExists()
        assertEquals(listOf("play", "next", "seek 150"), touch.did)
    }

    @Test fun `music that stopped is there for ten minutes, music that plays for as long as it does`() {
        val minute = 60_000L
        val playing = song().music
        assertTrue(playing.isFresh(500 * minute))
        val stopped = playing.copy(stoppedTs = 100 * minute)
        assertEquals(listOf(true, false), listOf(109 * minute, 110 * minute).map(stopped::isFresh))
    }

    @Test fun `dragging along the song seeks once and doesn't send the card away`() {
        val touch = FakeNow()
        compose.setContent { AugurTheme { MusicCard(song(), touch) } }
        compose.onNodeWithTag("song").performTouchInput { swipe(Offset(width * .1f, centerY), Offset(width * .5f, centerY), 400) }
        compose.waitForIdle()
        assertEquals(listOf("seek 100"), touch.did)
        assertEquals(emptyList<Now>(), touch.gone)
    }

    @Test fun `the music is a card where there is room and a line where there isn't`() {
        var room by mutableStateOf(300.dp)
        compose.setContent { AugurTheme { NowStack(listOf(song(), Now.Said("First")), room, FakeNow()) } }
        compose.onNodeWithTag("music").assertExists()
        compose.onNodeWithTag("now:First").assertExists()
        room = 100.dp
        compose.waitForIdle()
        compose.onNodeWithTag("music").assertDoesNotExist()
        compose.onNodeWithTag("now:music").assertExists()
        compose.onNodeWithTag("mark:First").assertExists()
    }

    // ------------------------------------------------------------ how home stacks up

    private fun stack(widgets: Int, line: Int) = compose.setContent {
        Box(Modifier.size(300.dp, 400.dp)) {
            HomeStack(HomeZone.entries, searchOnTop = false, top = 0, moving = false, HomeMeasure(), now = { Box(Modifier.height(line.dp).testTag("line")) }) { z ->
                Box(Modifier.height(if (z == HomeZone.WIDGETS) widgets.dp else 60.dp).testTag(z.name))
            }
        }
    }

    @Test fun `the now line takes free space when there is some`() {
        stack(widgets = 80, line = 50)
        assertTrue(at("line").bottom < at("ROW").top)
        assertTrue(at("WIDGETS").bottom < at("line").top)
    }

    @Test fun `without room it lies over the widgets and nothing moves`() {
        stack(widgets = 500, line = 50)
        assertTrue(at("line").bottom < at("ROW").top)
        assertTrue(at("WIDGETS").bottom > at("line").top)
        assertEquals("the widgets got more than the height left", 0f, at("WIDGETS").top, 1f)
        assertTrue(at("WIDGETS").bottom < at("ROW").top)
    }

    // ------------------------------------------------------------ the bare wallpaper

    @Test fun `turning double-tap off works without leaving home`() {
        var on by mutableStateOf(true)
        var locked = 0
        compose.setContent { AugurTheme { Box(Modifier.size(300.dp).testTag("home").emptyTaps(on, { locked++ }, {})) } }
        compose.onNodeWithTag("home").performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals(1, locked)
        on = false
        compose.waitForIdle()
        compose.onNodeWithTag("home").performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals(1, locked)
    }
}
