package com.muthukumar.augur.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.data.Cell
import com.muthukumar.augur.core.data.SpanLimits
import com.muthukumar.augur.core.design.AugurTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Widget edit gestures must use the group as it is now. The gesture loops are keyed on the group
 * only, so they used to keep the callbacks (and the cell) from the first composition: after a move,
 * the next drag or resize started from the old cell and the widget jumped back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class WidgetEditGestureTest {
    @get:Rule val compose = createComposeRule()

    private val limits = SpanLimits(2, 2, 1, 1, 4, 4)
    private fun group(cell: Cell) = WidgetGroup(7, cell, listOf(StackWidget(7, null, "clock", "Clock", "Clock", null, limits)))

    @Test fun `a drag after the group moved starts from its new cell`() {
        var current by mutableStateOf(group(Cell(0, 0, 2, 2)))
        val seen = mutableListOf<Cell>()
        var ended = 0
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(200.dp)) {
                    val g = current
                    EditOverlay(
                        group = g, selected = true, stackTarget = false,
                        onSelect = {}, onMoveStart = {},
                        onMove = { _, _ -> seen += g.cell },
                        onMoveEnd = { ended++ },
                    )
                }
            }
        }
        // First drag: starts the overlay's gesture loop.
        compose.onNodeWithTag("widget:7").performTouchInput { swipeRight() }
        compose.waitForIdle()
        // The drop placed the group somewhere else (vm.placeGroup), same key.
        current = group(Cell(2, 1, 2, 2))
        compose.waitForIdle()
        seen.clear()
        // Second drag: must start from the new cell.
        compose.onNodeWithTag("widget:7").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertTrue("no drag was reported", seen.isNotEmpty())
        assertTrue("drag used a stale cell: ${seen.distinct()}", seen.all { it == Cell(2, 1, 2, 2) })
        assertEquals(2, ended)
    }

    @Test fun `a resize after the group moved starts from its new cell`() {
        var current by mutableStateOf(group(Cell(0, 0, 2, 2)))
        val seen = mutableListOf<Cell>()
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(300.dp)) {
                    val g = current
                    ResizeHandles(g, onResize = { _, _ -> seen += g.cell }, onResizeEnd = {})
                }
            }
        }
        compose.onNodeWithTag("resize:RIGHT").performTouchInput { swipeRight() }
        compose.waitForIdle()
        current = group(Cell(1, 2, 2, 2))
        compose.waitForIdle()
        seen.clear()
        compose.onNodeWithTag("resize:RIGHT").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertTrue("no resize was reported", seen.isNotEmpty())
        assertTrue("resize used a stale cell: ${seen.distinct()}", seen.all { it == Cell(1, 2, 2, 2) })
    }

    @Test fun `a drag survives the recompositions it causes`() {
        // The real grid recomposes on every cell the drag crosses (edit.preview), handing the
        // overlay new callbacks each time. The drag must keep going and end once.
        var crossed by mutableStateOf(0)
        var moves = 0
        var ended = 0
        compose.setContent {
            AugurTheme {
                Box(Modifier.size(300.dp)) {
                    val n = crossed // read in composition: every move recomposes this scope
                    EditOverlay(
                        group = group(Cell(0, 0, 2, 2)), selected = true, stackTarget = n < 0,
                        onSelect = {}, onMoveStart = {},
                        onMove = { _, _ -> moves++; crossed = n + 1 },
                        onMoveEnd = { ended++ },
                    )
                }
            }
        }
        compose.onNodeWithTag("widget:7").performTouchInput {
            down(center)
            repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(12f, 0f)) }
            up()
        }
        compose.waitForIdle()
        assertTrue("the drag stopped after $moves moves", moves >= 8)
        assertEquals("the drag must end exactly once", 1, ended)
    }
}
