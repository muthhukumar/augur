package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.data.Cell
import com.muthukumar.augur.core.data.GridItem
import com.muthukumar.augur.core.data.SpanLimits
import com.muthukumar.augur.core.data.WidgetGrid
import com.muthukumar.augur.core.design.AugurTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Touches on real hosted-widget views, on a grid of 4 × 80 dp columns and 80 dp rows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp-mdpi")
class WidgetGridTest {
    @get:Rule val compose = createComposeRule()

    private val did = mutableListOf<String>()
    private var groups by mutableStateOf(emptyList<WidgetGroup>())

    private val keeper = object : WidgetKeeper {
        override fun best(g: WidgetGroup): Int? = null
        override fun shown(group: Int, w: HomeWidget?) = Unit
        override fun tapped(w: HomeWidget) { did += "tap ${w.id}" }
        override fun swiped(w: HomeWidget) { did += "past ${w.id}" }
        override fun remove(id: Int) = Unit
        override fun stack(moving: Int, target: Int) { did += "stack $moving on $target" }
        override fun place(key: Int, cell: Cell) {
            did += "place $key at ${cell.col},${cell.row}"
            val next = WidgetGrid.place(groups.map { GridItem(it.key, it.cell) }, key, cell, 4).associate { it.key to it.cell }
            groups = groups.map { it.copy(cell = next.getValue(it.key)) }
        }
    }
    private val touch = object : WidgetTouch {
        override fun hold(group: WidgetGroup, w: HomeWidget, at: Rect?) { did += "hold ${w.id}" }
        override fun moving(on: Boolean) { did += if (on) "lift" else "down" }
    }

    private fun widget(id: Int) = HomeWidget(id, AppWidgetProviderInfo(), "pkg$id", "W$id", "App", null, SpanLimits(2, 1, 1, 1, 4, 4))
    private fun group(vararg ids: Int, cell: Cell) = WidgetGroup(ids.first(), cell, ids.map(::widget))

    private fun show(vararg start: WidgetGroup) {
        groups = start.toList()
        compose.setContent {
            AugurTheme {
                Box(Modifier.fillMaxWidth().height(320.dp)) {
                    WidgetGridZone(keeper, { context, _, _ -> HomeWidgetView(context) }, groups, GridSpec(4, 80f, 80f, maxRows = 4), visit = 0, touch)
                }
            }
        }
    }

    private fun touch(at: TouchInjectionScope.() -> Unit) = compose.onNodeWithTag("widgets").performTouchInput(at).let { compose.waitForIdle() }

    private fun pass(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    /** Holds at [from], carries by [by] and lets go. The grid is one row high until something is in the hand, then four. */
    private fun carry(from: Offset, by: List<Offset> = emptyList()) {
        touch { down(from) }
        pass(600)
        touch { by.forEach { moveBy(it) }; up() } // at once: waiting in between is holding still
        pass(600)
    }

    @Test fun `a tap is the widget's own, and a hold opens its menu`() {
        show(group(1, cell = Cell(0, 0, 2, 1)))
        touch { click(Offset(40f, 40f)) }
        carry(Offset(40f, 40f))
        assertEquals(listOf("tap 1", "hold 1"), did)
    }

    @Test fun `a widget moved twice starts the second time from where it is`() {
        show(group(1, cell = Cell(0, 0, 2, 1)))
        carry(Offset(40f, 40f), listOf(Offset(40f, 0f), Offset(40f, 0f)))
        assertEquals(listOf("hold 1", "lift", "place 1 at 1,0", "down"), did)
        did.clear()
        carry(Offset(120f, 40f), listOf(Offset(40f, 0f), Offset(40f, 0f)))
        assertEquals(listOf("hold 1", "lift", "place 1 at 2,0", "down"), did)
    }

    @Test fun `held over another widget it joins it, passing over it moves it there`() {
        show(group(1, cell = Cell(0, 0, 2, 1)), group(2, cell = Cell(2, 0, 2, 1)))
        touch { down(Offset(40f, 40f)) }
        pass(600)
        touch { moveBy(Offset(80f, 0f)); moveBy(Offset(80f, 0f)) }
        pass(600)
        touch { up() }
        assertEquals("stack 1 on 2", did.first { it.startsWith("stack") || it.startsWith("place") })
        did.clear()
        carry(Offset(40f, 40f), listOf(Offset(80f, 0f), Offset(80f, 0f)))
        assertEquals("place 1 at 2,0", did.first { it.startsWith("stack") || it.startsWith("place") })
        assertEquals("the one that was there makes room", Cell(0, 0, 2, 1), groups.first { it.key == 2 }.cell)
    }

    @Test fun `a sideways swipe turns a stack and is not a tap`() {
        show(group(1, 2, cell = Cell(0, 0, 4, 1)))
        touch { down(Offset(280f, 40f)); repeat(8) { moveBy(Offset(-30f, 0f)) }; up() }
        pass(1000)
        touch { click(Offset(40f, 40f)) }
        assertEquals(listOf("past 1", "tap 2"), did)
    }
}
