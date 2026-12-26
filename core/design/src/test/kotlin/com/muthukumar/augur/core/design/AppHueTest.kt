package com.muthukumar.augur.core.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppHueTest {
    private fun icon(vararg parts: Pair<Int, Int>) = parts.flatMap { (color, n) -> List(n) { color } }.toIntArray()

    @Test fun `an icon's mark decides, not its white ground or its edges`() {
        val red = AppHue.dominant(icon(0xFFFFFFFF.toInt() to 400, 0xFFFF0000.toInt() to 120, 0x40FFFF00 to 56))
        assertTrue("red is near 29 on the OKLCH wheel: $red", red in 15f..45f)
        val blue = AppHue.dominant(icon(0xFF1A73E8.toInt() to 300, 0xFFFBBC04.toInt() to 60))
        assertTrue("blue wins over a little yellow: $blue", blue in 240f..275f)
    }

    @Test fun `a grey icon has no hue`() {
        assertEquals(AppHue.NONE, AppHue.dominant(icon(0xFF000000.toInt() to 300, 0xFFEEEEEE.toInt() to 276)))
        assertEquals(AppHue.NONE, AppHue.dominant(IntArray(576)))
    }
}
