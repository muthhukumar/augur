package com.muthukumar.augur.feature.search

import org.junit.Assert.assertEquals
import org.junit.Test

class DustTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test fun `dust starts after two weeks and is full at sixty days`() {
        assertEquals(0f, dust(now - 13 * day, now), 0f)
        assertEquals(0f, dust(now - 14 * day, now), 0f)
        assertEquals(.5f, dust(now - 37 * day, now), 0f)
        assertEquals(1f, dust(now - 60 * day, now), 0f)
        assertEquals(1f, dust(now - 400 * day, now), 0f)
    }
}
