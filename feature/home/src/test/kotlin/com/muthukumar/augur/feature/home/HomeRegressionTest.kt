package com.muthukumar.augur.feature.home

import android.content.ComponentName
import android.os.Process
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.toCtx
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Ranked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/** Regressions in home: cards, the row's pages, search A–Z, the dock, double-tap to lock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class HomeRegressionTest {
    @get:Rule val compose = createComposeRule()

    private val t0 = Instant.parse("2026-11-24T09:30:00Z").toEpochMilli()
    private val snapshot = ContextSnapshot(0, t0, HourOfWeek.of(t0, ZoneOffset.UTC), false, 7L, Motion.STILL, false, false, 2, null, null)

    private fun app(pkg: String, label: String = pkg) =
        AppEntry(pkg, label, ComponentName(pkg, "$pkg.Main"), Process.myUserHandle(), 0L)

    private fun entry(pkg: String, slot: Int) = RowEntry(Ranked(Cand(pkg), 0.2, null, slot), app(pkg), null, null)

    private fun row(slots: List<String?>, more: List<String> = emptyList()) = LiveRow(
        slots = slots.mapIndexed { i, k -> k?.let { entry(it, i + 1) } },
        more = more.mapIndexed { i, k -> entry(k, slots.size + i + 1) },
        top8 = emptyList(), p = emptyMap(), widgets = emptyList(),
        ctx = snapshot.toCtx(), snapshot = snapshot, contextId = 0, placeName = null, rungMask = 1, shown = emptyList(),
    )

    private val actions = object : RowActions {
        override suspend fun appIcon(app: AppEntry, px: Int) = null
        override suspend fun entryIcon(e: RowEntry, px: Int) = null
        override fun open(e: RowEntry, bounds: androidx.compose.ui.geometry.Rect?) = Unit
        override fun menu(e: RowEntry) = Unit
    }

    // ---------------------------------------------------------------- cards

    @Test fun `the next card of the same kind shows after a swipe dismisses one`() {
        // Dismissing a routine card brings the next routine straight in, in the same composition
        // (the card zone keys its transition on the card's kind). It used to inherit the swiped-away
        // offset and sit off screen, invisible.
        var card by mutableStateOf<HomeCard>(HomeCard.ModeProposal(1, "Weekdays 09–11 · Office"))
        compose.setContent {
            AugurTheme {
                Box(Modifier.fillMaxSize().testTag("zone")) {
                    HomeCardView(card, onClick = {}, onDismiss = { card = HomeCard.ModeProposal(2, "Weekends 10–12 · Home") }, onName = {})
                }
            }
        }
        compose.onNodeWithText("Weekdays 09–11 · Office").assertExists()
        // The card itself (the node with "Dismiss card"), swiped across its full width.
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        val node = compose.onNodeWithText("Weekends 10–12 · Home").fetchSemanticsNode()
        val zone = compose.onNodeWithTag("zone").fetchSemanticsNode().boundsInRoot
        assertTrue("the new card is off screen at ${node.boundsInRoot}", node.boundsInRoot.left >= zone.left && node.boundsInRoot.right <= zone.right)
    }

    // ---------------------------------------------------------------- row pages

    @Test fun `the row has no second page when nothing is behind it`() {
        compose.setContent { AugurTheme { PredictionRow(row(listOf("a", "b", "c", "d")), 0, actions) } }
        compose.onNodeWithTag("rowDots").assertDoesNotExist()
        compose.onNodeWithTag("row").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        // Still on the first page: swiping used to land on an empty one.
        compose.onNodeWithTag("slot:a").assertExists()
    }

    @Test fun `the row keeps its second page when there are more apps`() {
        compose.setContent { AugurTheme { PredictionRow(row(listOf("a", "b", "c", "d"), more = listOf("e")), 0, actions) } }
        compose.onNodeWithTag("rowDots").assertExists()
        compose.onNodeWithTag("row").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithTag("slot:e").assertExists()
    }

    // ---------------------------------------------------------------- search A–Z

    @Test fun `A–Z with accented labels doesn't crash and has one header per letter`() {
        // The collator sorts "Éclair" between "Earth" and "Email": headers E, É, E used the same key twice.
        val apps = listOf(app("earth", "Earth"), app("eclair", "Éclair"), app("email", "Email"), app("files", "Files"))
        val noIcons = object : SearchIcons {
            override suspend fun app(a: AppEntry, px: Int) = null
            override suspend fun shortcut(s: ShortcutEntry, px: Int) = null
        }
        val noLaunch = object : SearchLauncher {
            override suspend fun app(a: AppEntry, source: LaunchSource, slot: Int?, bounds: androidx.compose.ui.geometry.Rect?) = true
            override suspend fun shortcut(s: ShortcutEntry, bounds: androidx.compose.ui.geometry.Rect?) = true
            override suspend fun suggested(e: RowEntry, rank: Int, bounds: androidx.compose.ui.geometry.Rect?) = true
        }
        compose.setContent { AugurTheme { SearchContent(apps, emptyList(), emptyList(), { 0.0 }, noIcons, noLaunch, onClose = {}) } }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithText("E").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("É").fetchSemanticsNodes().size)
        compose.onNodeWithText("Éclair").assertExists()
    }

    @Test fun `A–Z letters fold accents and send the rest to #`() {
        assertEquals('E', azLetter("Éclair"))
        assertEquals('E', azLetter("earth"))
        assertEquals('M', azLetter("  Maps"))
        assertEquals('#', azLetter("1Password"))
        assertEquals('#', azLetter(""))
    }

    // ---------------------------------------------------------------- dock

    @Test fun `the action sheet doesn't call an off dock full`() {
        assertFalse(dockFull(emptyList()))
        assertFalse(dockFull(listOf("a", null)))
        assertTrue(dockFull(listOf("a", "b")))
    }

    @Test fun `pinning into a mode's dock keeps the apps past the visible slots`() {
        // A 7-app mode dock shown at 4 slots: replacing slot 3 used to save only the 4 visible apps.
        assertEquals(listOf("a", "b", "x", "d", "e", "f", "g"), pinIntoModeDock(listOf("a", "b", "c", "d", "e", "f", "g"), "x", 2))
        // Past the end of a short list: appended.
        assertEquals(listOf("a", "b", "x"), pinIntoModeDock(listOf("a", "b"), "x", 3))
        // Already in the dock: it moves, it isn't doubled.
        assertEquals(listOf("b", "x"), pinIntoModeDock(listOf("x", "b", "c"), "x", 2))
    }

    // ---------------------------------------------------------------- double-tap to lock

    @Test fun `turning double-tap off takes effect without leaving home`() {
        var off by mutableStateOf(false)
        var locks = 0
        compose.setContent {
            AugurTheme {
                Box(
                    Modifier.size(300.dp).testTag("home")
                        .homeTaps(editing = false, doubleTapOff = off, onTap = {}, onDoubleTap = { locks++ }, onLongPress = {}),
                )
            }
        }
        compose.onNodeWithTag("home").performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals(1, locks)
        off = true // Settings → Home → Double-tap to lock: off
        compose.waitForIdle()
        compose.onNodeWithTag("home").performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals("double-tap still locked after it was turned off", 1, locks)
    }

    // ---------------------------------------------------------------- a drag whose source goes away

    @Test fun `a drag is cancelled, not left in the air, when its source leaves the screen`() {
        // Search closed (Home, uninstall) mid-drag: the icon stayed on home and search could never be seen again.
        var shown by mutableStateOf(true)
        var started = 0; var dropped = 0; var cancelled = 0
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(300.dp).testTag("stage")) {
                    if (shown) {
                        Box(
                            Modifier.size(100.dp).testTag("source").holdToDrag(
                                onTap = {}, onHold = {}, onHoldStart = {},
                                onDragStart = { started++ }, onDrop = { dropped++ }, onCancel = { cancelled++ },
                            ),
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("source").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(androidx.compose.ui.geometry.Offset(80f, 80f))
        }
        compose.runOnIdle { assertEquals(1, started) }
        shown = false
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(0, dropped)
            assertEquals(1, cancelled)
        }
    }

    // ---------------------------------------------------------------- cards close

    @Test fun `the weekly card closes with its button or a swipe, and a short swipe leaves it in place`() {
        var dismissed = 0
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(360.dp).testTag("zone")) {
                    HomeCardView(HomeCard.Message("This week in numbers"), onClick = {}, onDismiss = { dismissed++ }, onName = {})
                }
            }
        }
        val card = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
        val left = card.fetchSemanticsNode().boundsInRoot.left
        card.performTouchInput { down(center); repeat(6) { moveBy(androidx.compose.ui.geometry.Offset(-12f, 0f), 100) }; up() }
        compose.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(left, card.fetchSemanticsNode().boundsInRoot.left, 1f)
        compose.onNodeWithTag("cardClose").performClick()
        assertEquals(1, dismissed)
        card.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(2, dismissed)
    }
}
