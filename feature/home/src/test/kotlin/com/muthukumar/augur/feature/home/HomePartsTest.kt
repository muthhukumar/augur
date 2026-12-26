package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.getOrNull
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.context.ToCall
import com.muthukumar.augur.core.context.Vocab
import com.muthukumar.augur.core.data.AwayForm
import kotlin.math.abs
import org.junit.Assert.assertFalse
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppDays
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Todo
import com.muthukumar.augur.core.context.Limit
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.Music
import com.muthukumar.augur.core.context.Playback
import com.muthukumar.augur.core.context.Position
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Tint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class HomePartsTest {
    @get:Rule val compose = createComposeRule()

    private fun at(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun suggestions(row: () -> LiveRow?, touch: HomeTouch = FakeTouch(), news: (String) -> AppNews = { AppNews() }) = compose.setContent {
        AugurTheme { row().let { Suggestions(it, HomeLayout.DEFAULT, it?.lit().orEmpty(), news, null, canCarry = true, touch) } }
    }

    // ------------------------------------------------------------ the suggested apps

    @Test fun `only the few he probably wants are in colour`() {
        assertEquals(setOf("a"), row("a", "b", "c", "d", p = listOf(.7, .1, .05, .05)).lit())
        assertEquals(setOf("a", "b", "c"), row("a", "b", "c", "d", "e", p = listOf(.2, .15, .12, .08, .08)).lit())
        assertEquals("never more than four", 4, row("a", "b", "c", "d", "e", "f", "g", "h", p = List(8) { .1 }).lit().size)
        assertEquals("an app he hardly wants stays dark", setOf("a"), row("a", "b", "c", p = listOf(.06, .04, .04)).lit())
        assertEquals("the likeliest one, not the first one", setOf("b"), row("a", "b", p = listOf(.1, .6)).lit())
        assertEquals(emptySet<String>(), row(null, null).lit())
    }

    @Test fun `an app in the dock is in colour when it is one of the likeliest`() {
        val row = row("a", "b", "c", p = listOf(.2, .05, .05)).copy(p = mapOf("a" to .2, "b" to .05, "c" to .05, "phone" to .3, "camera" to .01))
        assertEquals(setOf("phone", "a"), row.lit(listOf("phone", "camera", "unknown")))
        assertEquals(setOf("a"), row.lit(listOf("camera")))
    }

    @Test fun `all apps take the same room`() {
        suggestions({ row("a", "b", "c", "d", "e", "f", "g", "h", p = listOf(.6)) })
        assertEquals(1, "abcdefgh".map { at("tile:$it").size }.distinct().size)
    }

    @Test fun `coming home has the apps at their new places at once`() {
        var row by mutableStateOf(row("a", "b", "c", "d", "e", "f", "g", "h"))
        compose.mainClock.autoAdvance = false
        suggestions({ row })
        compose.mainClock.advanceTimeByFrame()
        val first = at("tile:a")
        compose.runOnUiThread { row = row("b", "a", "c", "d", "e", "f", "g", "h"); Snapshot.sendApplyNotifications() }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertEquals("there, and whole: not growing in again", first, at("tile:b"))
    }

    @Test fun `TalkBack hears how much of his limit is used, and how far past it he is`() {
        var opens by mutableStateOf(15)
        suggestions({ row("a", "b") }, news = { if (it == "a") AppNews(Limit("a", 20, opens)) else AppNews() })
        compose.onNodeWithTag("tile:a", useUnmergedTree = true).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Opened 15 of 20 times today"))
        opens = 23
        compose.onNodeWithTag("tile:a", useUnmergedTree = true).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Opened 23 of 20 times today"))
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

    // ------------------------------------------------------------ what is going on now

    private class FakeNow : NowTouch {
        val gone = mutableListOf<Now>()
        val did = mutableListOf<String>()
        override suspend fun icon(app: AppEntry, px: Int) = null
        override suspend fun sign(app: AppEntry, px: Int) = null
        override fun open(now: Now) { did += "open ${now.id}" }
        override fun dismiss(now: Now) { gone += now }
        override fun name(place: Now.NamePlace, name: String) { did += "name $name" }
        override fun play(now: Now) { did += "play" }
        override fun skip(ahead: Boolean) { did += if (ahead) "next" else "previous" }
        override fun seek(ms: Long) { did += "seek ${ms / 1000}" }
        override fun answer(word: Now.Word, knew: Boolean) { did += if (knew) "knew ${word.word.word}" else "again ${word.word.word}" }
        override fun finish(task: Now.Do) { did += "finish ${task.task.id}" }
        override fun undo(task: Now.Do) { did += "undo ${task.task.id}" }
        override fun back(task: Now.Do, at: BackWhen) { did += "back ${at.says}" }
        override suspend fun choose(task: Todo): Boolean { did += "choose ${task.id}"; return true }
        override fun close(tap: CloseTap) { did += "close $tap" }
        override fun wake() { did += "wake" }
        override fun loud(): List<Friend> = emptyList()
        override fun hushed(): List<AppEntry> = emptyList()
        override suspend fun photo(f: Friend, px: Int) = null
    }

    private fun things(list: () -> List<Now>, touch: NowTouch = FakeNow(), room: Dp = 400.dp) =
        compose.setContent { AugurTheme { Box(Modifier.fillMaxWidth()) { var front by remember { mutableStateOf<Any?>(null) }; Things(list(), room, touch, front) { front = it } } } }

    @Test fun `swiping a thing away brings the next one up, open`() {
        val touch = FakeNow()
        var list by mutableStateOf(listOf(Now.Said("First"), Now.Said("Second")))
        things({ list }, touch)
        val small = at("now:Second").height
        compose.onNodeWithTag("now:First").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf<Now>(Now.Said("First")), touch.gone)
        list = list.drop(1)
        compose.waitForIdle()
        assertTrue(at("now:Second").left in 0f..50f)
        assertTrue(at("now:Second").height > small)
    }

    /** Every frame of the stack, standing on an edge as on home, while [change] plays: how high it is, and where its last card ends. */
    private fun film(change: () -> Unit): List<Pair<Float, Float>> {
        compose.mainClock.autoAdvance = false
        change()
        return List(60) {
            compose.mainClock.advanceTimeByFrame()
            val cards = compose.onAllNodes(SemanticsMatcher("card") { n -> n.config.getOrNull(SemanticsProperties.TestTag)?.let { it.startsWith("now:") || it == "stage" } == true }).fetchSemanticsNodes().map { it.boundsInRoot }
            (compose.onNodeWithTag("stack").fetchSemanticsNode().size.height.toFloat()) to (cards.maxOfOrNull { it.bottom } ?: -1f)
        }.also { compose.mainClock.autoAdvance = true }
    }

    private fun standing(list: () -> List<Now>, touch: NowTouch = FakeNow()) = compose.setContent {
        AugurTheme {
            Box(Modifier.fillMaxWidth().height(500.dp), contentAlignment = Alignment.BottomCenter) {
                var front by remember { mutableStateOf<Any?>(null) }
                Box(Modifier.testTag("stack")) { Things(list(), 400.dp, touch, front) { front = it } }
            }
        }
    }

    /** No frame goes further than a sixth of the way, and none goes back. */
    private fun assertCalm(film: List<Pair<Float, Float>>, from: Float, to: Float) {
        val heights = listOf(from) + film.map { it.first }
        assertEquals(to, heights.last(), 1f)
        heights.zipWithNext { a, b ->
            assertTrue("jumped from $a to $b in $heights", abs(b - a) <= abs(to - from) / 6 + 2)
            assertTrue("went back from $a to $b in $heights", if (to >= from) b >= a - 2 else b <= a + 2)
        }
    }

    @Test fun `a thing that comes or goes moves the stack without a jump, and what is below it stands still`() {
        var list by mutableStateOf(listOf<Now>(Now.Said("Last")))
        standing({ list })
        compose.onNodeWithText("Last").assertIsDisplayed()
        fun high() = compose.onNodeWithTag("stack").fetchSemanticsNode().size.height.toFloat()
        val one = high()
        var film = film { list = listOf(Now.Said("New"), Now.Said("Last")) }
        val two = high()
        assertTrue(two > one)
        assertCalm(film, one, two)
        assertEquals(1, film.map { it.second }.distinct().size)
        film = film { list = listOf(Now.Said("Last")) }
        assertCalm(film, two, one)
        assertEquals(1, film.map { it.second }.distinct().size)
        film = film { list = emptyList() }
        assertCalm(film, one, 0f)
        compose.onNodeWithText("Last").assertDoesNotExist()
        film = film { list = listOf(Now.Said("Last")) }
        assertCalm(film, 0f, one)
    }

    @Test fun `a row opens where it is, and what is below it stands still`() {
        val list = listOf(Now.Said("First"), Now.Quiet("06:45", "7 h", 1_000), Now.Said("Last"))
        standing({ list })
        val before = compose.onNodeWithTag("stack").fetchSemanticsNode().size.height.toFloat()
        val film = film { compose.onNodeWithTag("now:${list[1].id}").performTouchInput { click() } }
        assertCalm(film, before, film.last().first)
        assertEquals(1, film.map { it.second }.distinct().size)
        val tops = list.map { at("now:${it.id}").top }
        assertEquals(tops.sorted(), tops)
        assertTrue(at("now:${list[1].id}").height > at("now:First").height)
    }

    @Test fun `what takes over from the open thing takes its card`() {
        var list by mutableStateOf(listOf<Now>(Now.Said("First"), Now.Said("Last")))
        standing({ list })
        val before = compose.onNodeWithTag("stack").fetchSemanticsNode().size.height.toFloat()
        val film = film { list = listOf(Now.Said("Next"), Now.Said("Last")) }
        assertTrue(film.all { it.first >= before - 2 })
        compose.onNodeWithText("First").assertDoesNotExist()
        compose.onNodeWithText("Next").assertIsDisplayed()
    }

    @Test fun `a thing that comes back while it goes stays`() {
        var list by mutableStateOf(listOf<Now>(Now.Said("First")))
        standing({ list })
        compose.mainClock.autoAdvance = false
        list = emptyList()
        repeat(8) { compose.mainClock.advanceTimeByFrame() }
        list = listOf(Now.Said("First"))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("First").assertIsDisplayed()
    }

    @Test fun `a word hides its meaning until he asks for it, and then he answers`() {
        val touch = FakeNow()
        val vocab = Vocab("7", "ephemeral", "adjective", "Lasting a short time", "", "", 0)
        var told by mutableStateOf<Told?>(null)
        things({ listOf(Now.Said("First"), Now.Word(vocab, null, told, 1)) }, touch)
        compose.onNodeWithText("ephemeral").performTouchInput { click() }
        compose.waitForIdle()
        compose.onNodeWithText("Lasting a short time").assertDoesNotExist()
        compose.onNodeWithText("Knew it").assertDoesNotExist()
        compose.onNodeWithText("Show").performTouchInput { click() }
        compose.waitForIdle()
        compose.onNodeWithText("Lasting a short time").assertIsDisplayed()
        compose.onNodeWithText("Again").performTouchInput { click() }
        assertEquals(listOf("again ephemeral"), touch.did)
        told = Told.AGAIN
        compose.waitForIdle()
        compose.onNodeWithText("Fluency brings it back soon").assertIsDisplayed()
        compose.onNodeWithText("Again").assertDoesNotExist()
    }

    @Test fun `a short swipe leaves a thing where it was`() {
        val touch = FakeNow()
        things({ listOf(Now.Said("First")) }, touch)
        val left = at("now:First").left
        compose.onNodeWithTag("now:First").performTouchInput { down(center); repeat(5) { moveBy(Offset(-12f, 0f), 120) }; advanceEventTime(300); up() }
        compose.waitForIdle()
        assertEquals(emptyList<Now>(), touch.gone)
        assertEquals(left, at("now:First").left, 1f)
    }

    @Test fun `home shows at most three things, and fewer where there is no room`() {
        var room by mutableStateOf(400.dp)
        val four = listOf("1", "2", "3", "4").map(Now::Said)
        compose.setContent { AugurTheme { Things(four, room, FakeNow(), null) { } } }
        fun shown() = four.filter { compose.onAllNodesWithTag("now:${it.text}").fetchSemanticsNodes().isNotEmpty() }.map { it.text }
        assertEquals(listOf("1", "2", "3"), shown())
        room = 210.dp
        compose.waitForIdle()
        assertEquals(listOf("1", "2"), shown())
        room = 60.dp
        compose.waitForIdle()
        assertEquals(listOf("1"), shown())
    }

    private fun todo(id: String, title: String) = Todo(id, title, LocalDate.of(2026, 12, 21), null, false, "")
    private fun doing(mark: Mark? = null) = Now.Do(todo("a", "Buy a charger"), null, false, "Today", mark, listOf(BackWhen("In an hour", "in an hour", untilTs = 1), BackWhen("Tomorrow", "tomorrow")))

    /** What is open decides whether the music has a card, and that how much room is left for the rest. */
    @Test fun `music and a tall card come to rest in any room`() {
        var room by mutableStateOf(120.dp)
        val choose = Now.Choose(listOf("a", "b", "c", "d").map { todo(it, "Task $it") }, null, 1)
        compose.setContent { AugurTheme { NowStack(listOf(choose, song(), Now.Said("First")), room, FakeNow()) } }
        for (r in 120..620 step 20) { room = r.dp; compose.waitForIdle() }
        compose.onNodeWithTag("choose:a").assertExists()
    }

    @Test fun `a task can be done, and given back for later`() {
        val touch = FakeNow()
        var now by mutableStateOf(doing())
        things({ listOf(now) }, touch)
        compose.onNodeWithText("Tomorrow").assertDoesNotExist()
        compose.onNodeWithContentDescription("Give it back later").performClick()
        compose.onNodeWithText("Tomorrow").performClick()
        compose.onNodeWithText("Done").performClick()
        now = doing(Mark.Done("14:12"))
        compose.onNodeWithText("Done at 14:12, saved in Northstar").assertExists()
        compose.onNodeWithText("Undo").performClick()
        assertEquals(listOf("back tomorrow", "finish a", "undo a"), touch.did)
    }

    @Test fun `closing the day stops at a missing alarm and asks`() {
        val touch = FakeNow()
        var closing by mutableStateOf<Closing?>(null)
        things({ listOf(Now.Close(null, 3, 1, null, 1, closing)) }, touch)
        compose.onNodeWithText("3 done, 1 left, no alarm yet").assertExists()
        compose.onNodeWithText("Close").performClick()
        closing = Closing(Scene.NO_ALARM, emptyList(), offer = "06:45")
        compose.onNodeWithText("Set 06:45").performClick()
        compose.onNodeWithText("No alarm").performClick()
        assertEquals(listOf("close BEGIN", "close SET_ALARM", "close NO_ALARM"), touch.did)
    }

    @Test fun `a tap on a waiting thing does it, and a question opens instead`() {
        val touch = FakeNow()
        things({ listOf(Now.Said("First"), Now.New(app("signal", "Signal")), Now.NamePlace(1, 6)) }, touch)
        compose.onNodeWithTag("now:new:signal").performTouchInput { click() }
        assertEquals(listOf("open new:signal"), touch.did)
        compose.onNodeWithTag("now:place:1").performTouchInput { click() }
        compose.onNodeWithText("Office").performTouchInput { click() }
        assertEquals(listOf("open new:signal", "name Office"), touch.did)
    }

    @Test fun `times are said the way people say them`() {
        assertEquals(listOf("5 min", "1 h", "7 h 35", "8 h 05"), listOf(5, 60, 455, 485).map(::span))
    }

    // ------------------------------------------------------------ his limit

    private fun days(vararg opens: Int) = AppDays(List(3) { 600 }, opens.map { n -> List(n) { 480 + it * 10 } })

    @Test fun `the card says what a limit would have meant`() {
        val d = days(10, 30, 20)
        assertEquals("Each bar is a day. Usually it is 20 times. Drag the line to set a limit.", meaning(d, null))
        assertEquals("You went past this on all 3 days, usually at 08:40.", meaning(d, 5))
        assertEquals("You stayed under this on all 3 days.", meaning(d, 30))
        assertTrue(meaning(d, 15), meaning(d, 15).startsWith("You went past this on 2 of 3 days"))
        assertEquals("Augur doesn't know a whole day of this app yet.", meaning(days(), 5))
    }

    @Test fun `touching the chart sets the limit once, when the finger lets go`() {
        var most by mutableStateOf<Int?>(null)
        var done = 0
        compose.setContent { AugurTheme { LimitChart(days(100, 100), most, Grounds.paper, { most = it }, { done++ }) } }
        compose.onNodeWithTag("limit").performTouchInput { down(Offset(centerX, height * .2f)); moveTo(Offset(centerX, height * .5f)); }
        assertEquals(0, done)
        compose.onNodeWithTag("limit").performTouchInput { up() }
        assertEquals(1, done)
        assertEquals(55f, most!!.toFloat(), 2f)
    }

    // ------------------------------------------------------------ out of the wallpaper's way

    private var shownForm by mutableStateOf(AwayForm.BUBBLE)
    private lateinit var pinched: Aside

    @Test fun `a pinch puts home away, and only the bubble opens it again`() {
        lateinit var aside: Aside
        val said = mutableListOf<Boolean>()
        var opened = 0
        var held = 0
        compose.setContent {
            AugurTheme {
                aside = rememberAside(rememberAugurHaptics(), AwayForm.BUBBLE, away = false) { said += it }
                aside.place = with(LocalDensity.current) { Offset(200.dp.toPx(), 200.dp.toPx()) }
                CompositionLocalProvider(LocalAside provides aside) {
                    Box(Modifier.size(300.dp).testTag("page").pinchedAside(aside) {}) {
                        Layout({ Box(Modifier.gathered().size(300.dp).testTag("app").holdable({ opened++ }, {})) }) { parts, c ->
                            val app = parts.single().measure(c)
                            layout(app.width, app.height) { if (!aside.isGone) app.place(0, 0) }
                        }
                        PutAway(aside, setOf("Asha called"), { aside.settle(away = false) }, { held++ })
                    }
                }
            }
        }
        fun pinch(from: Float, to: Float) = compose.onNodeWithTag("page").performTouchInput {
            pinch(center - Offset(width * from, 0f), center - Offset(width * to, 0f), center + Offset(width * from, 0f), center + Offset(width * to, 0f), 300)
        }
        pinch(.45f, .42f)
        compose.waitForIdle()
        assertEquals("a small pinch goes back", 0f, aside.progress, .01f)
        assertFalse(aside.isAway)
        pinch(.45f, .15f)
        compose.waitForIdle()
        assertTrue(aside.isAway && aside.isGone)
        compose.onNodeWithTag("page").performTouchInput { click(Offset(20f, 20f)) }
        pinch(.15f, .45f)
        compose.waitForIdle()
        assertTrue("a tap or a pinch on the wallpaper leaves it away", aside.isAway && aside.isGone)
        assertEquals("no app under the fingers opened", 0, opened)
        compose.onNodeWithTag("away").performTouchInput { longClick() }
        assertEquals("holding it asks what it should be", 1, held)
        assertTrue(aside.isAway)
        compose.onNodeWithTag("away").assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Home is put away. Asha called"))).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(0f, aside.progress, .01f)
        assertEquals(listOf(true, false), said)
        compose.onNodeWithTag("away").assertDoesNotExist()
        compose.onNodeWithTag("app").performTouchInput { click() }
        assertEquals(1, opened)
    }

    @Test fun `two fingers that only rest on home leave it as it is`() {
        lateinit var aside: Aside
        var form by mutableStateOf(AwayForm.BUBBLE)
        compose.setContent {
            AugurTheme {
                aside = rememberAside(rememberAugurHaptics(), form, away = false) {}
                aside.place = with(LocalDensity.current) { Offset(200.dp.toPx(), 200.dp.toPx()) }
                Box(Modifier.size(300.dp).testTag("page").pinchedAside(aside) {}) { PutAway(aside, emptySet(), {}, {}) }
            }
        }
        fun touch(what: TouchInjectionScope.() -> Unit) { compose.onNodeWithTag("page").performTouchInput(what); compose.waitForIdle(); assertEquals("$form", 0f, aside.progress, .001f); assertFalse(aside.isAway) }
        for (f in AwayForm.entries) {
            form = f
            compose.waitForIdle()
            touch { down(0, Offset(100f, 200f)); down(1, Offset(400f, 500f)) }
            // One finger comes off and goes down again somewhere else, and a third one joins.
            touch { up(1) }
            touch { down(1, Offset(200f, 260f)) }
            touch { down(2, Offset(600f, 600f)) }
            touch { up(0); up(1); up(2) }
            // Both on the same spot.
            touch { down(0, Offset(300f, 300f)); down(1, Offset(300f, 300f)) }
            touch { up(0); up(1) }
        }
    }

    @Test fun `however quick the pinch, home takes its time to go in`() {
        for (form in AwayForm.entries) {
            lateinit var aside: Aside
            compose.mainClock.autoAdvance = false
            shownForm = form
            if (form == AwayForm.BUBBLE) compose.setContent {
                AugurTheme {
                    val it = rememberAside(rememberAugurHaptics(), shownForm, away = false) { }
                    pinched = it
                    Box(Modifier.size(300.dp).testTag("page").pinchedAside(it) {})
                }
            }
            compose.mainClock.advanceTimeByFrame()
            aside = pinched
            compose.onNodeWithTag("page").performTouchInput { pinch(center - Offset(width * .45f, 0f), center - Offset(width * .1f, 0f), center + Offset(width * .45f, 0f), center + Offset(width * .1f, 0f), 60) }
            assertTrue(aside.isAway)
            compose.mainClock.advanceTimeBy(400)
            assertTrue("$form: still on its way", aside.progress in .3f..<.8f && !aside.isGone)
            compose.mainClock.advanceTimeBy(900)
            assertTrue("$form: all of it is in", aside.isGone)
            compose.runOnIdle { aside.settle(away = false) }
            compose.mainClock.advanceTimeBy(300)
            assertTrue("$form: and out it comes the same way", aside.progress in .3f..<.9f)
            compose.mainClock.advanceTimeBy(900)
            assertTrue(aside.isWhole)
        }
    }

    @Test fun `home that starts put away is put away again when he leaves`() {
        lateinit var aside: Aside
        val said = mutableListOf<Boolean>()
        compose.setContent { AugurTheme { aside = rememberAside(rememberAugurHaptics(), AwayForm.HOLE, away = true) { said += it } } }
        compose.runOnIdle { aside.settle(away = false) }
        compose.waitForIdle()
        assertTrue(aside.isWhole)
        compose.runOnIdle { aside.rest() }
        compose.waitForIdle()
        assertTrue(aside.isGone)
        assertEquals(listOf(false, true), said)
    }

    @Test fun `home comes back the way he left it`() {
        lateinit var aside: Aside
        compose.setContent { AugurTheme { aside = rememberAside(rememberAugurHaptics(), AwayForm.CAT, away = true) { } } }
        compose.waitForIdle()
        assertTrue(aside.isAway && aside.isGone)
    }

    // ------------------------------------------------------------ the people he calls

    private class FakeCalls : CallTouch {
        val did = mutableListOf<String>()
        override suspend fun photo(f: Friend, px: Int) = null
        override fun call(f: Friend) { did += "call ${f.name}" }
        override fun hold(held: Held) { did += "hold ${(held as Held.Person).friend.name}" }
    }

    private fun friend(name: String, due: Boolean = false, missed: Boolean = false) = ToCall(Friend(name, name, listOf("1"), null), due, if (missed) 1L else null)

    @Test fun `four faces, a tap calls and a hold asks`() {
        val touch = FakeCalls()
        compose.setContent { AugurTheme { CallRow(listOf("Asha", "Bala", "Chitra", "Deepa", "Elan").map { friend(it) }, touch) } }
        compose.onNodeWithTag("caller:Elan").assertDoesNotExist()
        assertEquals(1, listOf("Asha", "Bala", "Chitra", "Deepa").map { at("caller:$it").size }.distinct().size)
        compose.onNodeWithTag("caller:Bala").performTouchInput { click() }
        compose.onNodeWithTag("caller:Deepa").performTouchInput { longClick() }
        assertEquals(listOf("call Bala", "hold Deepa"), touch.did)
    }

    @Test fun `the one to call now opens up with their name, the others stay beside`() {
        var people by mutableStateOf(listOf(friend("Asha"), friend("Bala"), friend("Chitra"), friend("Deepa")))
        compose.setContent { AugurTheme { CallRow(people, FakeCalls()) } }
        val height = at("callers").height
        people = listOf(friend("Chitra", due = true), friend("Asha"), friend("Bala"), friend("Deepa"))
        compose.waitForIdle()
        compose.onNodeWithText("Chitra", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(at("caller:Chitra").width > 3 * at("caller:Asha").width)
        assertTrue(listOf("Asha", "Bala", "Deepa").map { at("caller:$it").left }.let { it == it.sorted() && it.first() > at("caller:Chitra").right })
        assertEquals("nothing below it moves", height, at("callers").height)
        people = listOf(friend("Bala", missed = true), friend("Asha"))
        compose.waitForIdle()
        compose.onNodeWithText("Missed call", useUnmergedTree = true).assertIsDisplayed()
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
        var room by mutableStateOf(320.dp)
        compose.setContent { AugurTheme { NowStack(listOf(song(), Now.Said("First")), room, FakeNow()) } }
        compose.onNodeWithTag("music").assertExists()
        compose.onNodeWithTag("now:First").assertExists()
        room = 220.dp
        compose.waitForIdle()
        compose.onNodeWithTag("music").assertDoesNotExist()
        compose.onNodeWithTag("now:music").assertExists()
        compose.onNodeWithTag("now:First").assertExists()
    }

    // ------------------------------------------------------------ how home stacks up

    private val zones = HomeZone.entries - HomeZone.PEOPLE

    private fun stack(widgets: Int, line: Int) = compose.setContent {
        AugurTheme {
            Box(Modifier.size(300.dp, 400.dp)) {
                HomeStack(zones, searchOnTop = false, top = 0, moving = false, HomeMeasure(), now = { Box(Modifier.height(line.dp).testTag("line")) }) { z ->
                    Box(Modifier.height(if (z == HomeZone.WIDGETS) widgets.dp else 60.dp).testTag(z.name))
                }
            }
        }
    }

    @Test fun `what touches stands on one sheet of glass, the widgets on none`() {
        val (w, p, r, d, s) = HomeZone.entries
        assertEquals(listOf(listOf(w), listOf(p, r, d, s)), blocks(listOf(w, p, r, d, s)))
        assertEquals(listOf(listOf(r), listOf(w), listOf(d, s)), blocks(listOf(r, w, d, s)))
        assertEquals(listOf(listOf(d)), blocks(listOf(d)))
        assertEquals(emptyList<List<HomeZone>>(), blocks(emptyList()))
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

    @Test fun `faces are shown over the wallpaper, never over a widget or a card`() {
        var widgets by mutableIntStateOf(0)
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(300.dp, 600.dp)) {
                    HomeStack(zones, searchOnTop = false, top = 0, moving = false, HomeMeasure(), people = { Box(Modifier.size(50.dp).testTag("people")) }, now = { Box(Modifier.height(130.dp).testTag("line")) }) { z ->
                        Box(Modifier.height(if (z == HomeZone.WIDGETS) widgets.dp else 60.dp).testTag(z.name))
                    }
                }
            }
        }
        for (height in 0..400 step 20) {
            widgets = height
            compose.waitForIdle()
            val shown = compose.onAllNodesWithTag("people").fetchSemanticsNodes().firstOrNull { it.layoutInfo.isPlaced }?.boundsInRoot ?: continue
            assertTrue("widgets of $height", shown.bottom < minOf(at("line").top, if (height > 0) at("WIDGETS").top else Float.MAX_VALUE))
        }
        widgets = 40
        compose.waitForIdle()
        compose.onNodeWithTag("people").assertIsDisplayed()
        widgets = 400
        compose.waitForIdle()
        compose.onNodeWithTag("people").assertIsNotDisplayed()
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
