package com.muthukumar.augur.core.data

import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.HomeLayout as HomeLayoutProto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private val d = HomeLayout.DEFAULT

    @Test fun `stored layout round-trips`() {
        val l = d.copy(
            order = listOf(HomeZone.DOCK, HomeZone.ROW, HomeZone.WIDGETS, HomeZone.PEOPLE, HomeZone.SEARCH),
            search = SearchPosition.TOP, dockSlots = 7, peopleHidden = true,
            rowHidden = true, rowLines = 1, putAway = true,
        )
        val s = HomeLayouts.write(AugurSettings.getDefaultInstance(), l)
        assertEquals(l, HomeLayouts.of(s))
        assertEquals(listOf(HomeZone.DOCK, HomeZone.WIDGETS), HomeLayouts.of(s).visible)
        assertEquals(0, HomeLayouts.of(s).rowSlots)
    }

    /** A layout saved by the version with cards, or with tiles in three sizes, keeps its order. A part that is new since goes where it belongs. */
    @Test fun `a layout from before the tiles still reads`() {
        val old = HomeLayoutProto.newBuilder().addAllOrder(listOf("CARD", "ROW", "WIDGETS", "DOCK", "SEARCH")).setDockSlots(5).setRowLinesOfTiles(3).build()
        val l = HomeLayouts.of(AugurSettings.newBuilder().setHomeLayout(old).build())
        assertEquals(listOf(HomeZone.PEOPLE, HomeZone.ROW, HomeZone.WIDGETS, HomeZone.DOCK, HomeZone.SEARCH), l.order)
        assertEquals(8, l.rowSlots)
    }

    @Test fun `hiding and showing a zone`() {
        for (z in HomeZone.entries - HomeZone.WIDGETS) {
            val hidden = d.withHidden(z, true)
            assertTrue(hidden.isHidden(z))
            assertFalse(z in hidden.visible)
            assertEquals(d, hidden.withHidden(z, false))
        }
        assertEquals(SearchPosition.TOP, d.copy(search = SearchPosition.TOP).withHidden(HomeZone.SEARCH, false).search)
        assertFalse(HomeZone.SEARCH in d.copy(search = SearchPosition.TOP).visible) // drawn at the top instead
    }

    @Test fun `a zone trades places with its visible neighbour`() {
        assertEquals(listOf(HomeZone.WIDGETS, HomeZone.PEOPLE, HomeZone.DOCK, HomeZone.ROW, HomeZone.SEARCH), d.moved(HomeZone.DOCK, up = true).order)
        assertFalse(d.canMove(HomeZone.WIDGETS, up = true))
        assertFalse(d.canMove(HomeZone.SEARCH, up = false))
        // Past a hidden zone, which keeps its place.
        val hidden = d.copy(rowHidden = true)
        assertEquals(listOf(HomeZone.WIDGETS, HomeZone.DOCK, HomeZone.ROW, HomeZone.PEOPLE, HomeZone.SEARCH), hidden.moved(HomeZone.DOCK, up = true).order)
    }

    @Test fun `normalized clamps sizes and repairs the order`() {
        val n = HomeLayout(order = listOf(HomeZone.ROW, HomeZone.ROW), dockSlots = 9, rowLines = 5).normalized()
        assertEquals(listOf(HomeZone.WIDGETS, HomeZone.PEOPLE, HomeZone.ROW, HomeZone.DOCK, HomeZone.SEARCH), n.order)
        assertEquals(7, n.dockSlots)
        assertEquals(8, n.rowSlots)
        assertEquals(4, d.copy(rowLines = 1).rowSlots)
    }
}
