package com.muthukumar.augur.feature.search

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.provider.AlarmClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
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
import java.time.Duration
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
        rule.onNode(hasContentDescription("Seal, locked")).assertExists()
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
        waitTag("asked:${northstar.pkg}")
        rule.onNode(hasContentDescription("Northstar, looking")).assertExists()
        val before = top(hasText("Maps"))
        rule.runOnIdle { gate.complete(Unit) }
        pass()
        waitFor("Update PAN address")
        assertEquals(before, top(hasText("Maps")), 0.5f)
    }

    @Test fun `new text removes old finds at once and the lineup stays`() {
        val northstar = app("Northstar")
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        val host = FakeHost(
            listOf(northstar),
            answers = { query -> if (query == "pan") flowOf(listOf(Asked(northstar, listOf(find)))) else flowOf(listOf(Asked(northstar, null))) },
        )
        show(host)
        field.performTextInput("pan")
        pass()
        waitFor("Update PAN address")
        field.performTextReplacement("map")
        rule.waitForIdle()
        rule.onNode(hasText("Update PAN address")).assertDoesNotExist()
        rule.onNode(hasTestTag("asked:${northstar.pkg}")).assertExists()
        pass()
        rule.waitUntil(5_000) { host.askedFor.contains("map") }
        rule.onNode(hasText("Update PAN address")).assertDoesNotExist()
        rule.onNode(hasTestTag("asked:${northstar.pkg}")).assertExists()
    }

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

    @Test fun `a tap on an app in the lineup without finds opens it`() {
        val atlas = app("Atlas")
        val host = FakeHost(listOf(atlas), answers = { flowOf(listOf(Asked(atlas, emptyList()))) })
        show(host)
        field.performTextInput("pan")
        pass()
        waitTag("asked:${atlas.pkg}")
        rule.onNode(hasContentDescription("Atlas, nothing")).assertExists()
        rule.onNode(hasTestTag("asked:${atlas.pkg}")).performTouchInput { click() }
        rule.runOnIdle { assertEquals(listOf("open Atlas SEARCH"), host.did) }
    }

    @Test fun `a tap on a locked app in the lineup looks in it`() {
        val seal = app("Seal")
        val host = FakeHost(listOf(seal), answers = { flowOf(listOf(Asked(seal, null, locked = true))) })
        show(host)
        field.performTextInput("pan")
        pass()
        waitTag("asked:${seal.pkg}")
        rule.onNode(hasText("Look in Seal")).assertDoesNotExist()
        rule.onNode(hasTestTag("asked:${seal.pkg}")).performTouchInput { click() }
        rule.runOnIdle { assertEquals(listOf("lookIn Seal pan"), host.did) }
    }

    @Test fun `a tap on an app in the lineup scrolls to its first find`() {
        val apps = (1..20).map { app("Map %02d".format(it)) }
        val northstar = app("Northstar")
        val find = Find("f1", "Update PAN address", "A task, for Friday")
        val host = FakeHost(apps + northstar, answers = { flowOf(listOf(Asked(northstar, listOf(find)))) })
        show(host)
        field.performTextInput("map")
        pass()
        waitFor("Map 01")
        waitTag("asked:${northstar.pkg}")
        rule.onNode(hasTestTag("found:${northstar.pkg}:f1")).assertDoesNotExist()
        rule.onNode(hasTestTag("asked:${northstar.pkg}")).performTouchInput { click() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("found:${northstar.pkg}:f1")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasTestTag("found:${northstar.pkg}:f1")).assertIsDisplayed()
    }

    @Test fun `nothing typed has no lineup`() {
        val northstar = app("Northstar")
        val host = FakeHost(listOf(northstar), answers = { flowOf(listOf(Asked(northstar, null))) })
        show(host)
        pass()
        rule.onNode(hasTestTag("asked:${northstar.pkg}")).assertDoesNotExist()
        assertTrue(host.askedFor.isEmpty())
    }

    @Test fun `the lineup tells TalkBack what each app is doing`() {
        val northstar = app("Northstar")
        val atlas = app("Atlas")
        val seal = app("Seal")
        val maps = app("Maps")
        val host = FakeHost(
            listOf(northstar, atlas, seal, maps),
            answers = { flowOf(listOf(
                Asked(northstar, listOf(Find("1", "One", "first"), Find("2", "Two", "second"))),
                Asked(atlas, emptyList()),
                Asked(seal, null, locked = true),
                Asked(maps, null),
            )) },
        )
        show(host)
        field.performTextInput("pan")
        pass()
        waitTag("asked:${northstar.pkg}")
        rule.onNode(hasContentDescription("Northstar, 2 found")).assertExists()
        rule.onNode(hasContentDescription("Atlas, nothing")).assertExists()
        rule.onNode(hasContentDescription("Seal, locked")).assertExists()
        rule.onNode(hasContentDescription("Maps, looking")).assertExists()
    }
}
