package com.muthukumar.augur.feature.search

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.AlarmClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.context.Tile
import dev.tint.TintTheme
import java.time.Duration
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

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
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Alarm in", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        field.performImeAction()
        rule.waitUntil(5_000) { host.started.isNotEmpty() }
        val alarm = host.started.single()
        assertEquals(AlarmClock.ACTION_SET_ALARM, alarm.action)
        assertEquals(30, alarm.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
    }

    @Test fun `apps show at once while people load and don't move when they arrive`() {
        val gate = CompletableDeferred<Unit>()
        val host = FakeHost(listOf(app("Maps")), people = listOf(shortcut("Amma", "Messages", person = true)), peopleReady = gate)
        show(host)
        waitIcon("Maps")
        val before = top(hasContentDescription("Maps"))
        rule.runOnIdle { gate.complete(Unit) }
        waitIcon("Amma, Messages")
        assertEquals(before, top(hasContentDescription("Maps")), 0.5f)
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

    /** An app in the field has no words, only a name for TalkBack. */
    private fun waitIcon(name: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitTag(tag: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    /** Lets the main looper and Compose clock move past the ask delay and animations. */
    private fun pass(ms: Long = 200) {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun top(matcher: SemanticsMatcher): Float = rule.onNode(matcher).fetchSemanticsNode().boundsInRoot.top

    @Test fun `deleting a letter shows the new best result`() {
        show(FakeHost(listOf("Calculator", "Calendar", "Camera").map(::app) + (1..20).map { app("Card %02d".format(it)) }))
        field.performTextInput("cam")
        waitFor("Camera")
        field.performTextReplacement("ca")
        waitFor("Card 01")
        rule.onNodeWithText("Calculator").assertIsDisplayed()
    }

    @Test fun `typing on after scrolling shows the best result again`() {
        showSmall(FakeHost((1..60).map { app("Map %02d".format(it)) }))
        field.performTextInput("m")
        waitFor("Map 01")
        pass(600)
        rule.onNodeWithTag("sift").performTouchInput { repeat(3) { swipe(topCenter, bottomCenter, 300) } }
        pass(600)
        rule.onNodeWithText("Map 01").assertIsNotDisplayed()
        field.performTextInput("a")
        pass(600)
        rule.onNodeWithText("Map 01").assertIsDisplayed()
    }

    @Test fun `dragging along the letters brings each one to the top`() {
        showSmall(FakeHost(alphabet))
        waitIcon("Letters")
        val first = top(hasContentDescription("A one"))
        val letters = rule.onNodeWithContentDescription("Letters")
        letters.performTouchInput { down(center); moveBy(Offset(0f, viewConfiguration.touchSlop + 2f)) }
        // Half way down 26 letters.
        assertEquals(first, top(hasContentDescription("N one")), 0.5f)
        letters.performTouchInput { up() }
    }

    @Test fun `a swipe in from the letters' edge is left to Android, a tap goes to the letter`() {
        showSmall(FakeHost(alphabet))
        waitIcon("Letters")
        val first = top(hasContentDescription("A one"))
        val letters = rule.onNodeWithContentDescription("Letters")
        letters.performTouchInput { down(center); repeat(5) { moveBy(Offset(-20f, 2f)) }; up() }
        assertEquals(first, top(hasContentDescription("A one")), 0.5f)
        letters.performTouchInput { down(center); moveBy(Offset(0f, 4f)); cancel() }
        assertEquals(first, top(hasContentDescription("A one")), 0.5f)
        letters.performTouchInput { click(center) }
        assertEquals(first, top(hasContentDescription("N one")), 0.5f)
    }

    @Test fun `with room for all apps there are no letters`() {
        show(FakeHost(listOf("Maps", "Notes").map(::app)))
        waitIcon("Maps")
        rule.onNodeWithContentDescription("Letters").assertDoesNotExist()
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
        waitIcon("Old Map")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Old Map").performTouchInput { click() }
        rule.runOnIdle { assertEquals(listOf("open Old Map APP_LIST"), host.did) }
    }

    @Test fun `holding an app opens its card and holding an action does nothing`() {
        val host = FakeHost(listOf(app("Maps")))
        show(host)
        waitIcon("Maps")
        rule.onNodeWithContentDescription("Maps").performTouchInput { longClick() }
        rule.runOnIdle { assertEquals(listOf("hold Maps"), host.did) }
        rule.onNodeWithContentDescription(Tile.LOCK.label, substring = true).performTouchInput { longClick() }
        rule.runOnIdle { assertEquals(1, host.did.size) }
    }

    @Test fun `pulling down at the top closes, a scroll that ends there doesn't`() {
        val host = FakeHost(alphabet)
        showSmall(host)
        waitIcon("A one")
        val page = rule.onNodeWithTag("sift")
        page.performTouchInput { swipe(center, center.copy(y = center.y - 200f), 600) }
        page.performTouchInput { swipe(center, center.copy(y = bottom - 10f), 600) }
        rule.runOnIdle { assertTrue(host.did.isEmpty()) }
        page.performTouchInput { swipeDown() }
        rule.runOnIdle { assertEquals("close", host.did.single()) }
    }

    @Test fun `finds come after matching apps and before the web fallback`() {
        val japan = app("Japan")
        val northstar = app("Northstar")
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        val host = FakeHost(listOf(japan, northstar), answers = { flowOf(listOf(Asked(northstar, listOf(find)))) })
        show(host)
        field.performTextInput("pan")
        pass()
        waitFor("Update PAN address")
        waitFor("Look up “pan”")
        val appTop = top(hasText("Japan"))
        val findTop = top(hasText("Update PAN address"))
        val webTop = top(hasText("Look up “pan”"))
        assertTrue(findTop < appTop)
        assertTrue(findTop > webTop)
    }

    @Test fun `a likely locked app is first for pan`() {
        val seal = app("Seal")
        val host = FakeHost(listOf(seal), answers = { flowOf(listOf(Asked(seal, null, locked = true, likely = true))) })
        show(host)
        field.performTextInput("pan")
        pass()
        waitFor("Look in Seal")
        waitFor("Look up “pan”")
        assertTrue(top(hasText("Look in Seal")) > top(hasText("Look up “pan”")))
        rule.onNode(hasTestTag("locked:${seal.pkg}")).assertExists()
    }

    @Test fun `a likely locked app isn't first when an app starts with what is typed`() {
        val pancake = app("Pancake")
        val seal = app("Seal")
        val host = FakeHost(
            listOf(pancake, seal),
            answers = { flowOf(listOf(Asked(seal, null, locked = true, likely = true))) },
        )
        show(host)
        field.performTextInput("pan")
        pass()
        waitFor("Pancake")
        waitFor("Look in Seal")
        assertTrue(top(hasText("Pancake")) > top(hasText("Look in Seal")))
    }

    @Test fun `a late answer doesn't move the first result`() {
        val maps = app("Maps")
        val northstar = app("Northstar")
        val gate = CompletableDeferred<Unit>()
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        val host = FakeHost(
            listOf(maps, northstar),
            answers = { flow {
                emit(listOf(Asked(northstar, null)))
                gate.await()
                emit(listOf(Asked(northstar, listOf(find))))
            } },
        )
        show(host)
        field.performTextInput("map")
        pass()
        waitFor("Maps")
        pass(600)
        val before = top(hasText("Maps"))
        rule.runOnIdle { gate.complete(Unit) }
        pass()
        waitFor("Update PAN address")
        assertEquals(before, top(hasText("Maps")), 0.5f)
    }

    @Test fun `what his apps found stays while they look for the next letter`() {
        val northstar = app("Northstar")
        val gate = CompletableDeferred<Unit>()
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        show(FakeHost(listOf(northstar), answers = { query -> flow {
            emit(listOf(Asked(northstar, null)))
            if (query == "pana") gate.await()
            emit(listOf(Asked(northstar, if (query == "pan") listOf(find) else emptyList())))
        } }))
        field.performTextInput("pan")
        pass()
        waitFor("Update PAN address")
        pass(600)
        val before = top(hasText("Update PAN address"))
        field.performTextInput("a")
        pass(1_000)
        assertEquals("not gone, and not moved", before, top(hasText("Update PAN address")), .5f)
        rule.runOnIdle { gate.complete(Unit) }
        pass(600)
        rule.onNode(hasText("Update PAN address")).assertDoesNotExist()
    }

    @Test fun `that nothing matches is said once, when every app has answered`() {
        val northstar = app("Northstar")
        val gate = CompletableDeferred<Unit>()
        show(FakeHost(listOf(northstar, app("Quiz")), answers = { query -> flow {
            emit(listOf(Asked(northstar, null)))
            if (query == "quil") gate.await() else if (query == "quilt") awaitCancellation()
            emit(listOf(Asked(northstar, emptyList())))
        } }))
        val nothing = hasText("Nothing on this phone matches", substring = true)
        field.performTextInput("qui")
        waitFor("Quiz")
        pass(600)
        field.performTextInput("l")
        pass(250)
        rule.onNode(nothing).assertDoesNotExist()
        rule.onNodeWithText("Quiz").assertIsDisplayed() // the page stays as it is for a moment, instead of changing twice
        pass(600)
        waitFor("Look up “quil”")
        rule.onNode(nothing).assertDoesNotExist()
        rule.runOnIdle { gate.complete(Unit) }
        pass(600)
        rule.onNode(nothing).assertIsDisplayed()
        field.performTextInput("t")
        pass(300)
        rule.onNodeWithText("Nothing on this phone matches “quilt”").assertIsDisplayed()
    }

    /** The space that is left above a keyboard. */
    private fun showSmall(host: FakeHost) = rule.setContent { TintTheme { Box(Modifier.size(360.dp, 400.dp)) { SearchScreen(host) } } }

    @Test fun `a tap on a find opens it in its app`() {
        val northstar = app("Northstar")
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        val host = FakeHost(listOf(northstar), answers = { flowOf(listOf(Asked(northstar, listOf(find)))) })
        show(host)
        field.performTextInput("pan")
        pass()
        waitFor("Update PAN address")
        rule.onNode(hasTestTag("found:${northstar.pkg}:f1")).performTouchInput { click() }
        rule.runOnIdle { assertEquals(listOf("find Northstar f1"), host.did) }
    }

    @Test fun `Return opens the first find in its app`() {
        val northstar = app("Northstar")
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        val host = FakeHost(listOf(northstar), answers = { flowOf(listOf(Asked(northstar, listOf(find)))) })
        show(host)
        field.performTextInput("pan")
        pass()
        waitFor("Update PAN address")
        field.performImeAction()
        rule.runOnIdle { assertEquals(listOf("find Northstar f1"), host.did) }
    }

    @Test fun `a tap on the locked row looks in that app`() {
        val seal = app("Seal")
        val host = FakeHost(listOf(seal), answers = { flowOf(listOf(Asked(seal, null, locked = true, likely = true))) })
        show(host)
        field.performTextInput("pan")
        pass()
        waitFor("Look in Seal")
        rule.onNode(hasTestTag("locked:${seal.pkg}")).performTouchInput { click() }
        rule.runOnIdle { assertEquals(listOf("lookIn Seal pan"), host.did) }
    }

    @Test fun `what matches comes down and grows, the rest leaves, and all come back`() {
        show(FakeHost(listOf("Camera", "Clock", "Maps").map(::app)))
        waitIcon("Maps")
        val icon = rule.onNodeWithContentDescription("Camera").fetchSemanticsNode().boundsInRoot
        field.performTextInput("cam")
        waitFor("Camera")
        pass(600)
        val best = rule.onNodeWithText("Camera").fetchSemanticsNode().boundsInRoot
        assertTrue("$best is bigger than $icon", best.height > icon.height)
        rule.onNodeWithContentDescription("Maps").assertIsNotDisplayed()
        rule.onNodeWithContentDescription("Clock").assertIsNotDisplayed()
        field.performTextReplacement("")
        pass(600)
        assertEquals(icon, rule.onNodeWithContentDescription("Camera").fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithContentDescription("Maps").assertIsDisplayed()
    }

    @Test fun `new text removes old finds`() {
        val northstar = app("Northstar")
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        show(FakeHost(listOf(northstar), answers = { query -> flowOf(listOf(Asked(northstar, if (query == "pan") listOf(find) else null))) }))
        field.performTextInput("pan")
        pass()
        waitFor("Update PAN address")
        field.performTextReplacement("map")
        pass(600)
        rule.onNode(hasText("Update PAN address")).assertDoesNotExist()
    }

    @Test fun `a locked app is offered when nothing here matches, after the web`() {
        val seal = app("Seal")
        val maps = app("Maps")
        show(FakeHost(listOf(maps, seal), answers = { flowOf(listOf(Asked(seal, null, locked = true))) }))
        field.performTextInput("map")
        pass()
        waitFor("Maps")
        rule.onNode(hasText("Look in Seal")).assertDoesNotExist()
        field.performTextReplacement("quilt")
        pass()
        waitFor("Look in Seal")
        assertTrue(top(hasText("Look in Seal")) < top(hasText("Look up “quilt”")))
    }
}
