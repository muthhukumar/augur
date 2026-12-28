package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Brain
import com.muthukumar.augur.core.context.OverLimit
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.AugurTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The glass as a tank: where its number goes, and what it says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class TankTest {
    @get:Rule val compose = createComposeRule()

    private fun at(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test fun `the number stands on the water, and never on the callers or the search bar`() {
        val taken = listOf(12f..62f, 240f..290f)
        assertEquals(130f, numberAt(150f, 20f, taken))
        assertEquals("the search bar", 220f, numberAt(275f, 20f, taken))
        assertEquals("empty", 220f, numberAt(300f, 20f, taken))
        assertEquals("the callers", 62f, numberAt(60f, 20f, taken))
        assertEquals("full", 0f, numberAt(5f, 20f, emptyList()))
    }

    @Test fun `the card says which app and by how much`() {
        val past = OverLimit("yt", "YouTube", over = 25, limit = 90)
        assertEquals("YouTube is 25 min past your 1\u00A0h\u00A030" to "14 left of your brain today", words(Now.Over(past, 14, null, 1)))
        assertEquals("Brain capacity, 14 of 100 left. Red zone", said(Brain(14, red = true, past)))
        assertEquals("Brain capacity, 62 of 100 left", said(Brain(62, red = false, null)))
    }

    @Test fun `home is as it was without a number, and with one nothing on it moves`() {
        var brain by mutableStateOf<Brain?>(null)
        var opened = 0
        val zones = HomeZone.entries - HomeZone.WIDGETS
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(300.dp, 600.dp)) {
                    HomeStack(HomeZone.entries, searchOnTop = false, top = 0, moving = false, HomeMeasure(), tank = rememberTank(brain, Water.STILL), number = { brain?.let { BrainNumber(it) { opened++ } } }, now = { Box(Modifier) }) { z ->
                        Box(Modifier.fillMaxWidth().height(if (z == HomeZone.WIDGETS) 0.dp else 60.dp).testTag(z.name))
                    }
                }
            }
        }
        val before = zones.map { at(it.name) }
        compose.onNodeWithTag("brain").assertDoesNotExist()
        for (left in listOf(100, 62, 14, 0)) {
            brain = Brain(left, red = left < 20, null)
            compose.waitForIdle()
            assertEquals(before, zones.map { at(it.name) })
            val number = at("brain")
            assertTrue("$left covers a face or the search bar", listOf(HomeZone.PEOPLE, HomeZone.SEARCH).none { number.overlaps(at(it.name)) })
        }
        compose.onNodeWithTag("brain").assertContentDescriptionEquals("Brain capacity, 0 of 100 left. Red zone").performClick()
        assertEquals(1, opened)
        brain = null
        compose.waitForIdle()
        compose.onNodeWithTag("brain").assertDoesNotExist()
        assertEquals(before, zones.map { at(it.name) })
    }
}
