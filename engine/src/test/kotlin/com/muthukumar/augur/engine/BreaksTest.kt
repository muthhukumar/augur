package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BreaksTest {
    private val minute = 60_000L

    @Test fun `a long break is longer than four out of five of his`() {
        assertEquals(81 * minute, Breaks.long((1..100).map { it * minute }.shuffled()))
        assertNull(Breaks.long((1..49).map { it * minute }), "too few to tell")
    }

    @Test fun `being lit up by a notification doesn't end a break, an unlock does`() {
        val b = Break()
        b.screenOff(0)
        assertEquals(6 * minute, b.screenOn(6 * minute, locked = true))
        b.screenOff(6 * minute + 5_000)
        assertEquals(14 * minute, b.screenOn(14 * minute, locked = true), "counted from when he put it down")
        assertEquals(14 * minute, b.unlocked(14 * minute))
        assertEquals(0L, b.screenOn(20 * minute, locked = true))
        b.screenOff(20 * minute)
        assertEquals(minute, b.unlocked(21 * minute))
    }

    @Test fun `a phone that comes on without its lock is in use again`() {
        val b = Break()
        b.screenOff(0)
        assertEquals(3_000L, b.screenOn(3_000, locked = false))
        b.screenOff(20 * minute)
        assertEquals(minute, b.screenOn(21 * minute, locked = true))
    }
}
