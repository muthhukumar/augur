package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.engine.TalkTime
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek

private val AMMA = Friend("amma", "Amma", listOf("1"), null)
private val KARTHIK = Friend("karthik", "Karthik", listOf("2"), null)
private val ARUN = Friend("arun", "Arun", listOf("3"), null)
private val PRIYA = Friend("priya", "Priya Sharma", listOf("4"), null)

/** Remembers what was chosen and what was asked for. */
private class FakePeople(
    override val contactsAllowed: MutableStateFlow<Boolean> = MutableStateFlow(true),
    override val callsAllowed: MutableStateFlow<Boolean> = MutableStateFlow(true),
) : PeopleToChoose {
    override val chosen = MutableStateFlow(emptyList<String>())
    var oftenList = listOf<Friend>()
    var everyoneList = listOf<Friend>()
    var timesMap = emptyMap<String, TalkTime>()
    val did = mutableListOf<String>()
    var allowed = 0

    override fun allowPeople() { allowed++ }
    override suspend fun often(): List<Friend> = oftenList
    override suspend fun everyone(): List<Friend> = everyoneList
    override suspend fun times(): Map<String, TalkTime> = timesMap
    override suspend fun photo(f: Friend, px: Int): Bitmap? = null
    override fun choose(key: String) { did += "choose $key"; chosen.value = chosen.value + key }
    override fun drop(key: String) { did += "drop $key"; chosen.value = chosen.value - key }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class PeoplePickerTest {
    @get:Rule val compose = createComposeRule()

    private fun fake() = FakePeople().apply {
        oftenList = listOf(AMMA, KARTHIK)
        everyoneList = listOf(AMMA, ARUN, KARTHIK, PRIYA)
    }

    private fun show(people: FakePeople) {
        compose.setContent { AugurTheme { PeoplePicker(visible = true, people = people, onClose = {}) } }
    }

    private fun awaitPerson(key: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("person:$key").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun order(vararg keys: String): List<String> =
        keys.sortedBy { compose.onNodeWithTag("person:$it").fetchSemanticsNode().boundsInRoot.top }

    private fun toggleState(state: ToggleableState) = SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, state)

    @Test fun `a tap chooses and a second tap drops`() {
        val people = fake()
        show(people)
        awaitPerson("amma")
        compose.onNodeWithTag("person:amma")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(toggleState(ToggleableState.Off))
        compose.onNodeWithTag("person:amma").performClick()
        compose.waitForIdle()
        assertEquals(listOf("amma"), people.chosen.value)
        compose.onNodeWithTag("person:amma").assert(toggleState(ToggleableState.On))
        compose.onNodeWithTag("person:amma").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), people.chosen.value)
        assertEquals(listOf("choose amma", "drop amma"), people.did)
        compose.onNodeWithTag("person:amma").assert(toggleState(ToggleableState.Off))
    }

    @Test fun `the list keeps its order when someone is chosen`() {
        val people = fake()
        show(people)
        awaitPerson("amma")
        val before = order("amma", "karthik", "arun", "priya")
        assertEquals(listOf("amma", "karthik", "arun", "priya"), before)
        compose.onNodeWithTag("person:arun").performClick()
        compose.waitForIdle()
        assertEquals(listOf("arun"), people.chosen.value)
        assertEquals(before, order("amma", "karthik", "arun", "priya"))
    }

    @Test fun `typing finds someone by the start of a last name`() {
        val people = fake()
        show(people)
        awaitPerson("amma")
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("sha")
        compose.waitForIdle()
        compose.onNodeWithTag("person:priya").assertExists()
        compose.onNodeWithTag("person:amma").assertDoesNotExist()
        compose.onNodeWithText("You talk to them most").assertDoesNotExist()
        compose.onNodeWithText("Everyone").assertDoesNotExist()
        field.performTextReplacement("zzz")
        compose.waitForIdle()
        compose.onNodeWithText("Nobody is called \u201czzz\u201d").assertExists()
    }

    @Test fun `a row says when he usually talks, or nothing when there is no usual time`() {
        val people = fake().apply {
            timesMap = mapOf(
                "amma" to TalkTime(21 * 60, null),
                "karthik" to TalkTime(10 * 60, DayOfWeek.SUNDAY),
            )
        }
        show(people)
        awaitPerson("amma")
        compose.onNodeWithText("Most days, about 21:00").assertExists()
        compose.onNodeWithText("Sundays, about 10:00").assertExists()
        val words = compose.onNodeWithTag("person:arun").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf("Arun"), words)
    }

    @Test fun `without contacts the page asks and shows no list`() {
        val people = fake().apply { contactsAllowed.value = false }
        show(people)
        compose.waitForIdle()
        compose.onNodeWithText("Augur needs your contacts to show people here. They stay on this phone.").assertExists()
        compose.onNodeWithText("Allow").performClick()
        compose.waitForIdle()
        assertEquals(1, people.allowed)
        compose.onNodeWithTag("person:amma").assertDoesNotExist()
        compose.onNodeWithTag("person:arun").assertDoesNotExist()
    }

    @Test fun `without calls the list is still there and asks for calls above it`() {
        val people = fake().apply { callsAllowed.value = false }
        show(people)
        awaitPerson("amma")
        compose.onNodeWithText("Allow calls, so Augur learns when you talk").assertExists()
        compose.onNodeWithTag("person:amma").assertExists()
        compose.onNodeWithTag("person:arun").assertExists()
        compose.onNodeWithText("Allow calls, so Augur learns when you talk").performClick()
        compose.waitForIdle()
        assertEquals(1, people.allowed)
    }
}
