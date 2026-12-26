package com.muthukumar.augur.feature.search

import androidx.compose.ui.unit.IntSize
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriftTest {
    private val pull = sqrt(620f)
    private val field = At(18f, 100f, 44f, 0f)
    private val best = At(18f, -78f, 64f, 1f)

    @Test fun `a thing goes to its place without passing it, and rests there`() {
        val p = Piece(field, 1f, here = true)
        p.aim(best, here = true)
        var last = p.y
        var frames = 0
        while (p.step(1 / 120f, pull)) {
            assertTrue("never back, never past it", p.y <= last && p.y >= best.y)
            last = p.y
            frames++
        }
        assertEquals(best, p.at)
        assertTrue("well under a second: $frames frames", frames in 20..90)
        val frame = p.frame
        assertFalse(p.step(1 / 120f, pull))
        assertEquals("one that rests draws nothing", frame, p.frame)
    }

    @Test fun `a new letter in the middle of the way goes on from there`() {
        val p = Piece(field, 1f, here = true)
        p.aim(best, here = true)
        repeat(8) { p.step(1 / 120f, pull) }
        val before = p.y
        p.aim(field, here = true)
        p.step(1 / 120f, pull)
        assertTrue("it is still slowing down, not jumping", p.y < before + 1f && p.y > best.y)
    }

    @Test fun `what fell away can't be touched, and is there again when it matches`() {
        val p = Piece(field, 1f, here = true)
        p.aim(field.copy(y = 170f), here = false)
        while (p.step(1 / 120f, pull)) Unit
        assertTrue(p.gone)
        p.aim(field, here = true)
        assertFalse(p.gone)
    }

    @Test fun `the keyboard sliding in decides once what stands where`() {
        val room = Room(IntSize(1080, 2200))
        room.waited() // nothing known of a keyboard yet
        val seen = mutableSetOf<Int>()
        for (ime in 0..900 step 60) {
            room.sized(IntSize(1080, 2000 - maxOf(ime, 60)), ime, target = 900, bar = 60)
            seen += room.tight
        }
        assertEquals("the same from its first frame to its last", setOf(1100), seen)
        // He drags the list: the keyboard goes, there is more room at once, and the apps keep their columns.
        room.sized(IntSize(1080, 1300), 700, target = 0, bar = 60)
        assertEquals(1940, room.soon)
        assertEquals(1100, room.tight)
        assertEquals("next time it is right from the first frame", 1100, Room(IntSize(1080, 2200)).tight)
    }
}
