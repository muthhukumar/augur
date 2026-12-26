package com.muthukumar.augur.core.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignsTest {
    private val blue = 0xFF1A73E8.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val red = 0xFFE53935.toInt()

    private fun square(size: Int, fill: Int = 0) = IntArray(size * size) { fill }

    private fun IntArray.rect(size: Int, left: Int, top: Int, right: Int, bottom: Int, colour: Int) {
        for (y in top until bottom) for (x in left until right) this[y * size + x] = colour
    }

    private fun maskAt(mask: FloatArray, size: Int, x: Int, y: Int) = mask[y * size + x]

    private fun alpha(argb: Int) = argb ushr 24 and 0xff

    @Test fun `a white mark on a flat colour gives that mark`() {
        val size = 48
        val pixels = square(size, blue)
        pixels.rect(size, 16, 16, 32, 32, white)
        val mask = SignMaker.flat(pixels, size)!!
        assertEquals(1f, maskAt(mask, size, 24, 24), .001f)
        assertEquals(0f, maskAt(mask, size, 8, 8), .001f)
    }

    @Test fun `a red box with a white triangle keeps the hole`() {
        val size = 64
        val pixels = square(size)
        pixels.rect(size, 8, 8, 56, 56, red)
        for (y in 0 until 20) {
            val half = 1 + y * 10 / 19
            for (x in 32 - half until 32 + half) pixels[(24 + y) * size + x] = white
        }
        val mask = SignMaker.foreground(pixels, size)!!
        assertEquals(1f, maskAt(mask, size, 12, 12), .001f)
        assertEquals(0f, maskAt(mask, size, 32, 40), .001f)
    }

    @Test fun `a photo-like icon gives null`() {
        val size = 48
        val pixels = IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            when {
                x < size / 2 && y < size / 2 -> 0xFFE53935.toInt()
                x >= size / 2 && y < size / 2 -> 0xFF1E88E5.toInt()
                x < size / 2 -> 0xFF43A047.toInt()
                else -> 0xFFFDD835.toInt()
            }
        }
        assertNull(SignMaker.flat(pixels, size))
    }

    @Test fun `a mark that is nearly the whole square gives null`() {
        val size = 48
        val pixels = IntArray(size * size) { white }
        for (y in 20 until 28) for (x in 20 until 28) pixels[y * size + x] = 0
        assertNull(SignMaker.monochrome(pixels, size))
        assertNull(SignMaker.flat(IntArray(size * size) { blue }, size))
    }

    @Test fun `specks are gone and the result is trimmed and centred`() {
        val size = 48
        val out = 40
        val pixels = square(size, blue)
        pixels.rect(size, 4, 12, 20, 20, white)
        pixels.rect(size, 42, 3, 44, 5, white)
        val mask = SignMaker.flat(pixels, size)!!
        for (y in 3 until 5) for (x in 42 until 44) assertEquals(0f, maskAt(mask, size, x, y), 0f)
        val argb = SignMaker.frame(mask, size, out)
        fun a(x: Int, y: Int) = alpha(argb[y * out + x])
        assertEquals(0, a(20, 5))
        assertEquals(0, a(20, 34))
        assertTrue(a(20, 10) >= 128)
        assertTrue(a(20, 29) >= 128)
        assertTrue(a(0, 20) >= 128)
        assertTrue(a(39, 20) >= 128)
        assertEquals(0x00FFFFFF, argb[20 * out + 20] and 0x00FFFFFF)
    }
}
