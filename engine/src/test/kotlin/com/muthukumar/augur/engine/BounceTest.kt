package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BounceTest {
    @Test
    fun `a quick return is a bounce, a real use isn't`() {
        assertTrue(Bounce.isBounce(1_000, 3_500))
        assertTrue(Bounce.isBounce(1_000, 4_000))
        assertFalse(Bounce.isBounce(1_000, 4_001))
        assertFalse(Bounce.isBounce(5_000, 4_000))
    }
}
