package com.muthukumar.augur.core.context

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A tile that can't run says why and isn't recorded as used. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class TileBlockedTest {
    private val grantScreen = Intent("grant")
    private fun grant(n: TileNeed): Intent? = if (n == TileNeed.NO_FLASH) null else grantScreen

    @Test fun `no flashlight says so instead of failing after it was recorded`() {
        // Before: no grant screen meant "go ahead", so the use was recorded and torchId!! threw.
        assertEquals(TileOutcome.Failed(TileNeed.NO_FLASH.title), blocked(TileState(Tile.FLASHLIGHT, need = TileNeed.NO_FLASH), ::grant))
    }

    @Test fun `a missing grant opens its screen, and a ready tile runs`() {
        val out = blocked(TileState(Tile.DND, need = TileNeed.DND_ACCESS), ::grant)
        assertTrue(out is TileOutcome.Grant && out.intent === grantScreen)
        assertNull(blocked(TileState(Tile.FLASHLIGHT, on = false), ::grant))
    }
}
