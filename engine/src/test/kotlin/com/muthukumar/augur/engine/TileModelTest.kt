package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TileModelTest {
    private val hour = 3_600_000L
    private fun ctx(ts: Long, how: Int, place: Long? = 1, prev: String? = null) = Ctx(ts, how, false, place, "STILL", false, false, prev)
    private val tiles = listOf("flashlight", "dnd", "timer")
    private val all = listOf("flashlight", "lock", "dnd", "timer", "alarm", "now_playing", "calendar", "wifi")
    private fun ids(r: List<Ranked>) = r.map { TileModel.tileOf(it.cand.key) }

    @Test fun withNoUsesTheUsualOnesForTheTimeAreOffered() {
        val m = TileModel()
        repeat(50) { m.onApp(ctx(it * hour, it % 168)) }
        assertEquals(listOf("flashlight", "alarm", "dnd"), ids(m.quick(ctx(51 * hour, 23), all)))
        assertEquals(listOf("calendar", "timer", "dnd"), ids(m.quick(ctx(51 * hour, 8), all)))
        assertEquals("now_playing", ids(m.quick(ctx(51 * hour, 14).copy(headphones = true), all)).first())
        // A tile that can't run (no event coming up) is left out and the next one steps in.
        assertEquals(listOf("timer", "dnd", "flashlight"), ids(m.quick(ctx(51 * hour, 8), all - "calendar")))
        assertTrue(m.quick(ctx(51 * hour, 8), all).all { it.reason == null })
    }

    @Test fun aTileYouUseGoesFirstAndDropsBackWhenYouStop() {
        val m = TileModel()
        var ts = 0L
        repeat(3) { m.onTile("wifi", ctx(ts, 14)); ts += hour }
        assertEquals("wifi", ids(m.quick(ctx(ts, 14), all)).first())
        assertTrue("wifi" !in ids(m.quick(ctx(ts + 60 * 24 * hour, 14), all)))
    }

    @Test fun probabilityIsAgainstOpeningAnApp() {
        // 1 flashlight use per 4 home actions: p sits near 0.2, well above τ, and APP is never shown.
        val m = TileModel()
        var ts = 0L
        repeat(40) {
            repeat(3) { m.onApp(ctx(ts, 22)); ts += 60_000 }
            m.onTile("flashlight", ctx(ts, 22)); ts += 60_000
        }
        val r = m.rank(ctx(ts, 22), tiles)
        assertEquals(tiles.size, r.size)
        assertEquals(TileModel.key("flashlight"), r.first().cand.key)
        assertTrue(r.first().p in 0.1..0.6, "p ${r.first().p}")
        assertTrue(r.none { it.cand.key == TileModel.APP })
        assertEquals("flashlight", ids(m.quick(ctx(ts, 22), tiles)).first())
    }

    @Test fun quickActionsHoldAtMostTheRoomThereIs() {
        val m = TileModel()
        var ts = 0L
        repeat(30) { for (t in all) { m.onTile(t, ctx(ts, 10)); ts += 60_000 } }
        assertEquals(TileModel.QUICK_MAX, m.quick(ctx(ts, 10), all).size)
        assertEquals(TileModel.CHIP_MAX, m.quick(ctx(ts, 10), all, TileModel.CHIP_MAX).size)
    }

    @Test fun keys() {
        assertEquals("tile/dnd", TileModel.key("dnd"))
        assertEquals("tile/dnd", TileModel.cand("dnd").key)
        assertEquals("dnd", TileModel.tileOf("tile/dnd"))
        assertEquals(null, TileModel.tileOf("com.example.app"))
    }
}
