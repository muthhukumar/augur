package com.muthukumar.augur.core.context

import org.junit.Assert.assertEquals
import org.junit.Test

class DockSlotsTest {
    /** Seven slots, a dot for an empty one. */
    private fun dock(s: String) = s.map { if (it == '.') null else "$it" }
    private fun List<String?>.text() = joinToString("") { it ?: "." }

    @Test fun `moving to an empty slot leaves the others alone, else they make room`() {
        assertEquals("BC.A...", DockSlots.move(dock("ABC...."), 0, 2).let { DockSlots.move(it, 2, 3) }.text())
        assertEquals("BCA....", DockSlots.move(dock("ABC...."), 0, 2).text())
        assertEquals("CAB....", DockSlots.move(dock("ABC...."), 2, 0).text())
    }

    @Test fun `an app that joins lands under the finger and nobody leaves while there is room`() {
        assertEquals("AXBC...", DockSlots.put(dock("ABC...."), "X", 1, shown = 5).text())
        assertEquals("ABXC...", DockSlots.put(dock(".ABC..."), "X", 2, shown = 4).text())
        assertEquals("ABC.X..", DockSlots.put(dock("ABC...."), "X", 4, shown = 5).text())
    }

    @Test fun `in a full dock it takes the place of what was there, and slots off screen keep theirs`() {
        assertEquals("AXC.E..", DockSlots.put(dock("ABC.E.."), "X", 1, shown = 3).text())
    }

    @Test fun `an app already in the dock moves and isn't doubled`() {
        assertEquals("BCA....", DockSlots.put(dock("ABC...."), "A", 2, shown = 5).text())
        // It was past the slots on screen.
        assertEquals("AXC....", DockSlots.put(dock("ABC..X."), "X", 1, shown = 3).text())
    }
}
