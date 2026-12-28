package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.Brain
import com.muthukumar.augur.core.context.OverLimit
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.AugurTheme
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The glass as a tank, and what it says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class TankTest {
    @get:Rule val compose = createComposeRule()

    private fun at(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test fun `the card says which app and by how much`() {
        val past = OverLimit("yt", "YouTube", over = 25, limit = 90)
        assertEquals("YouTube is 25 min past your 1\u00A0h\u00A030" to "14 left of your brain today", words(Now.Over(past, 14, null, 1)))
        assertEquals("Brain capacity, 14 of 100 left. Red zone", said(Brain(14, red = true, past)))
        assertEquals("Brain capacity, 62 of 100 left", said(Brain(62, red = false, null)))
    }

    @Test fun `home is as it was without water, and with it nothing on it moves`() {
        var brain by mutableStateOf<Brain?>(null)
        val zones = HomeZone.entries - HomeZone.WIDGETS
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(300.dp, 600.dp)) {
                    HomeStack(HomeZone.entries, searchOnTop = false, top = 0, moving = false, HomeMeasure(), tank = rememberTank(brain, Water.STILL), now = { Box(Modifier) }) { z ->
                        Box(Modifier.fillMaxWidth().height(if (z == HomeZone.WIDGETS) 0.dp else 60.dp).testTag(z.name))
                    }
                }
            }
        }
        val before = zones.map { at(it.name) }
        compose.onNodeWithContentDescription("Brain", substring = true).assertDoesNotExist()
        for (left in listOf(100, 62, 14, 0)) {
            brain = Brain(left, red = left < 20, null)
            compose.waitForIdle()
            assertEquals(before, zones.map { at(it.name) })
            compose.onNodeWithContentDescription("Brain capacity, $left of 100", substring = true).assertExists()
        }
        brain = null
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Brain", substring = true).assertDoesNotExist()
        assertEquals(before, zones.map { at(it.name) })
    }

    @Test fun `tilted square fill covers full icon at 100 percent and leaves nothing at 0`() {
        val water = Water(mutableFloatStateOf(0f), mutableFloatStateOf((PI / 4).toFloat()), mutableFloatStateOf(0f))
        val body = Path()
        val line = Path()
        val square = Path().apply { addRect(Rect(0f, 0f, 100f, 100f)) }
        val clipped = Path()
        val size = Size(100f, 100f)

        water.fill(body, line, size, 1f, high = 3.75f, long = 100f, steps = 28)
        clipped.op(square, body, PathOperation.Difference)
        assertTrue("expected entire tilted square covered at 100%", clipped.isEmpty)

        water.fill(body, line, size, 0f, high = 3.75f, long = 100f, steps = 28)
        clipped.op(square, body, PathOperation.Intersect)
        assertTrue("expected no water in tilted square at 0%", clipped.isEmpty)

        water.shape(body, line, Offset(50f, 50f), 50f, .5f, own = 0f)
        assertTrue(!body.isEmpty && !line.isEmpty)
    }
}
