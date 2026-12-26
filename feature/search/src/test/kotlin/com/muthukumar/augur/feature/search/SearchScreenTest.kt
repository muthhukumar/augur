package com.muthukumar.augur.feature.search

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.context.Tile
import dev.tint.TintTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h914dp-xhdpi")
class SearchScreenTest {
    @get:Rule val rule = createComposeRule()
    private val field get() = rule.onNode(hasSetTextAction())
    private val alphabet = ('A'..'Z').flatMap { listOf(app("$it one"), app("$it two")) }

    private fun show(host: FakeHost) = rule.setContent { TintTheme { SearchScreen(host) } }

    @Test fun `Return opens the best result`() {
        val host = FakeHost(listOf("Calculator", "Calendar", "Maps").map(::app))
        show(host)
        field.assertIsFocused()
        field.performTextInput("map")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Maps")).fetchSemanticsNodes().isNotEmpty() }
        field.performImeAction()
        rule.runOnIdle { assertEquals(listOf("open Maps SEARCH"), host.did) }
    }

    @Test fun `Return uses the text as it is now, not the results still on screen`() {
        val host = FakeHost(listOf("Calendar", "Maps").map(::app))
        show(host)
        field.performTextInput("cal")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Calendar")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.autoAdvance = false
        field.performTextReplacement("map")
        field.performImeAction()
        rule.mainClock.autoAdvance = true
        rule.waitUntil(5_000) { host.did.isNotEmpty() }
        assertEquals(listOf("open Maps SEARCH"), host.did)
    }

    @Test fun `an alarm still being typed stays up and Return waits for the minutes`() {
        val host = FakeHost()
        show(host)
        field.performTextInput("alarm 7:3")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("One more digit for the minutes")).fetchSemanticsNodes().isNotEmpty() }
        field.performImeAction()
        rule.runOnIdle { assertTrue(host.started.isEmpty()) }
        field.performTextInput("0")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Set")).fetchSemanticsNodes().isNotEmpty() }
        field.performImeAction()
        rule.waitUntil(5_000) { host.started.isNotEmpty() }
        val alarm = host.started.single()
        assertEquals(AlarmClock.ACTION_SET_ALARM, alarm.action)
        assertEquals(30, alarm.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
    }

    @Test fun `apps show at once while people load and don't move when they arrive`() {
        val gate = CompletableDeferred<Unit>()
        val host = FakeHost(
            listOf(app("Maps")),
            people = listOf(shortcut("Amma", "Messages", person = true)),
            peopleReady = gate,
        )
        show(host)
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Maps")).fetchSemanticsNodes().isNotEmpty() }
        val before = rule.onNodeWithText("Maps").fetchSemanticsNode().boundsInRoot.top
        rule.runOnIdle { gate.complete(Unit) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Amma")).fetchSemanticsNodes().isNotEmpty() }
        val after = rule.onNodeWithText("Maps").fetchSemanticsNode().boundsInRoot.top
        assertEquals(before, after, 0.5f)
    }

    @Test fun `Return sets the alarm, and says so when no app can`() {
        val host = FakeHost(handles = false)
        show(host)
        field.performTextInput("alarm 6.45 pm")
        field.performImeAction()
        rule.waitUntil(5_000) { host.started.isNotEmpty() }
        assertEquals(AlarmClock.ACTION_SET_ALARM, host.started.single().action)
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("No app can do this")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `Return copies a sum and says so`() {
        show(FakeHost())
        field.performTextInput("12*450")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("5,400")).fetchSemanticsNodes().isNotEmpty() }
        field.performImeAction()
        rule.onNodeWithText("Copied").assertExists()
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        assertEquals("5400", clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun `someone found can be called or written to`() {
        val host = FakeHost(contacts = listOf(contact(1, "Amma")))
        show(host)
        field.performTextInput("amma")
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("Message Amma")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Message Amma").performTouchInput { down(center); up() }
        field.performImeAction()
        rule.runOnIdle { assertEquals(listOf(Intent.ACTION_SENDTO, Intent.ACTION_DIAL), host.started.map { it.action }) }
    }

    @Test fun `Return on a name to call asks for contacts when they aren't allowed`() {
        val host = FakeHost(contactsAllowed = false)
        show(host)
        field.performTextInput("call amma")
        field.performImeAction()
        rule.waitUntil(5_000) { host.did.isNotEmpty() }
        assertEquals(listOf("ask"), host.did)
    }

    private fun waitFor(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `deleting a letter shows the new best result`() {
        show(FakeHost(listOf("Calculator", "Calendar", "Camera").map(::app) + (1..20).map { app("Card %02d".format(it)) }))
        field.performTextInput("cam")
        waitFor("Camera")
        field.performTextReplacement("ca")
        waitFor("Card 01")
        rule.onNodeWithText("Calculator").assertIsDisplayed()
    }

    @Test fun `typing on after scrolling shows the best result again`() {
        show(FakeHost((1..25).map { app("Map %02d".format(it)) }))
        field.performTextInput("m")
        waitFor("Map 01")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(15)
        rule.onNodeWithText("Map 01").assertDoesNotExist()
        field.performTextInput("a")
        waitFor("Map 01")
        rule.onNodeWithText("Map 01").assertIsDisplayed()
    }

    @Test fun `dragging along the letters brings each one to the top`() {
        show(FakeHost(alphabet))
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("Letters")).fetchSemanticsNodes().isNotEmpty() }
        val letters = rule.onNodeWithContentDescription("Letters")
        letters.performTouchInput { down(center); moveBy(Offset(0f, viewConfiguration.touchSlop + 2f)) }
        // Half way down 26 letters.
        rule.onNodeWithText("N one").assertExists()
        rule.onNodeWithText("L two").assertDoesNotExist()
        letters.performTouchInput { up() }
    }

    @Test fun `a swipe in from the letters' edge is left to Android, a tap goes to the letter`() {
        show(FakeHost(alphabet))
        waitFor("All apps")
        val letters = rule.onNodeWithContentDescription("Letters")
        letters.performTouchInput { down(center); repeat(5) { moveBy(Offset(-20f, 2f)) }; up() }
        rule.onNodeWithText("A one").assertExists()
        letters.performTouchInput { down(center); moveBy(Offset(0f, 4f)); cancel() }
        rule.onNodeWithText("A one").assertExists()
        letters.performTouchInput { click(center) }
        rule.onNodeWithText("N one").assertExists()
        rule.onNodeWithText("A one").assertDoesNotExist()
    }

    @Test fun `the field lets the keyboard go as soon as search closes`() {
        var open by mutableStateOf(true)
        rule.setContent { TintTheme { SearchScreen(FakeHost(), open = open) } }
        field.assertIsFocused()
        open = false
        rule.waitForIdle()
        field.assertIsNotFocused()
        open = true
        rule.waitForIdle()
        field.assertIsFocused()
    }

    @Test fun `an app not opened for 60 days is still listed and opens with one tap`() {
        val old = app("Old Map")
        val day = 24L * 60 * 60 * 1000
        val host = FakeHost(listOf(old), lastOpened = mapOf(old.pkg to ZonedDateTime.now().toInstant().toEpochMilli() - 60 * day))
        show(host)
        waitFor("Old Map")
        rule.waitForIdle()
        rule.onNodeWithText("Old Map").performTouchInput { click() }
        rule.runOnIdle { assertEquals(listOf("open Old Map APP_LIST"), host.did) }
    }

    @Test fun `holding an app opens its card and holding an action does nothing`() {
        val host = FakeHost(listOf(app("Maps")))
        show(host)
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Maps")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Maps").performTouchInput { longClick() }
        rule.runOnIdle { assertEquals(listOf("hold Maps"), host.did) }
        rule.onNodeWithContentDescription(Tile.LOCK.label, substring = true).performTouchInput { longClick() }
        rule.runOnIdle { assertEquals(1, host.did.size) }
    }

    @Test fun `pulling down at the top closes, a scroll that ends there doesn't`() {
        val host = FakeHost(alphabet)
        show(host)
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("All apps")).fetchSemanticsNodes().isNotEmpty() }
        val page = rule.onNode(hasScrollToIndexAction())
        page.performTouchInput { swipe(center, center.copy(y = center.y - 200f), 600) }
        page.performTouchInput { swipe(center, center.copy(y = bottom - 10f), 600) }
        rule.runOnIdle { assertTrue(host.did.isEmpty()) }
        page.performTouchInput { swipeDown() }
        rule.runOnIdle { assertEquals("close", host.did.single()) }
    }
}
