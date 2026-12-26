package com.muthukumar.augur.feature.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SiftPlanTest {
    private fun named(vararg names: String) = names.map { SearchResult.App(app(it), MatchKind.PREFIX, .1) }
    private val web = SearchResult.Web("ca")

    @Test fun `the best result is lowest, and nothing lies over anything else`() {
        val results = named("Camera") + SearchResult.Found(app("Northstar"), Find("1", "Call", "Today")) + named("Clock", "Claude", "Calendar", "Canva", "Cards") + web
        val spots = ResultPlan(results, 360f).spots
        assertEquals(results.map { it.key }.toSet(), spots.keys)
        assertEquals(results.first().key, spots.maxBy { it.value.y }.key)
        // Upwards: a line starts where the one under it, with the name under its apps, has ended.
        val lines = spots.values.groupBy { it.y }.toSortedMap(reverseOrder()).values.map { it.first() }
        for ((low, high) in lines.zipWithNext()) assertTrue("$high over $low", high.y + high.size + (if (high.part == Part.BESIDE) ResultPlan.NAME else 0f) <= low.y)
        assertEquals("four side by side, then a new line", listOf(4, 1), spots.values.filter { it.part == Part.BESIDE }.groupBy { it.y }.values.map { it.size })
        assertTrue(spots.values.all { it.x >= 0f && it.x + it.size <= 360f })
    }

    @Test fun `rows that come and go never move the apps`() {
        val apps = named("Camera", "Clock", "Canva")
        val row = SearchResult.Found(app("Northstar"), Find("1", "Call", "Today"))
        val alone = ResultPlan(apps, 360f).spots
        val among = ResultPlan(listOf(apps[0], row, apps[1], web, apps[2]), 360f).spots
        assertEquals(alone, among.filterKeys { it in alone })
        assertEquals("the last of the others stays an icon", alone.getValue(apps[1].key), ResultPlan(apps.take(2) + web, 360f).spots.getValue(apps[1].key))
    }

    @Test fun `the field leaves room for the letters only when it scrolls`() {
        val few = FieldPlan(28, people = true, width = 360f, height = 400f)
        assertTrue(few.fits)
        assertEquals(360f - SIDE, few.app(5).x + few.app(5).size, .01f)
        assertEquals("people have a line of their own", listOf(0f, FieldPlan.PITCH), listOf(few.person(0).y, few.app(0).y))
        val many = FieldPlan(120, people = false, width = 360f, height = 400f)
        assertFalse(many.fits)
        assertEquals(360f - FieldPlan.LETTERS, many.app(5).x + many.app(5).size, .01f)
        assertEquals(20 * FieldPlan.PITCH - FieldPlan.GAP, many.high, .01f)
        val narrow = FieldPlan(120, people = false, width = 320f, height = 400f)
        assertEquals("they never touch", 5, narrow.columns)
        assertTrue(narrow.app(1).x - narrow.app(0).x >= FieldPlan.ICON + 8f)
    }
}
