package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class RowSignalsTest {

    // ---------------------------------------------------------------- slots that keep their place

    private fun brute(cost: Array<DoubleArray>): Double {
        val n = cost.size
        val m = cost[0].size
        var best = Double.MAX_VALUE
        fun go(i: Int, used: BooleanArray, acc: Double) {
            if (i == n) { best = minOf(best, acc); return }
            for (j in 0 until m) if (!used[j]) { used[j] = true; go(i + 1, used, acc + cost[i][j]); used[j] = false }
        }
        go(0, BooleanArray(m), 0.0)
        return best
    }

    @Test
    fun `hungarian finds the optimal assignment, square and rectangular`() {
        val rnd = Random(5)
        repeat(300) {
            val n = rnd.nextInt(1, 7)
            val m = rnd.nextInt(n, 7)
            val cost = Array(n) { DoubleArray(m) { rnd.nextInt(0, 9).toDouble() } }
            val a = SlotAssigner.hungarian(cost)
            assertEquals(n, a.toSet().size, "distinct columns")
            assertEquals(brute(cost), a.indices.sumOf { cost[it][a[it]] }, 1e-9)
        }
    }

    @Test
    fun `apps go to their usual slots, rank 1 stays in the first two`() {
        // Ranked a, b, c, d. Usually: d in slot 1, c in slot 2, b in slot 3, a in slot 4.
        val at = SlotAssigner.assign(listOf("a", "b", "c", "d"), listOf(0, 1, 2, 3), mapOf("a" to 3, "b" to 2, "c" to 1, "d" to 0))
        assertTrue(at[0] <= 1, "rank 1 in slot 1 or 2, got ${at[0] + 1}")
        assertEquals(4, at.toSet().size)
        assertEquals(0, at[3], "d gets its usual slot 1")
        // The least total distance from the usual slots that keeps rank 1 in front (4 here).
        val usual = listOf(3, 2, 1, 0)
        assertEquals(4, at.indices.sumOf { abs(at[it] - usual[it]) })
    }

    @Test
    fun `without history the ranked order is kept`() {
        assertEquals(listOf(0, 1, 2, 3), SlotAssigner.assign(listOf("a", "b", "c", "d"), listOf(0, 1, 2, 3), emptyMap()))
        assertEquals(listOf(0, 1, 2), SlotAssigner.assign(listOf("a", "b", "c"), listOf(0, 1, 2, 3), emptyMap()))
    }

    @Test
    fun `an app predicted again sits where it usually does`() {
        // Instagram usually in slot 3: ranked second today, it still goes to slot 3.
        val at = SlotAssigner.assign(listOf("mail", "insta", "maps"), listOf(0, 1, 2, 3), mapOf("insta" to 2, "mail" to 0))
        assertEquals(0, at[0])
        assertEquals(2, at[1])
    }

    @Test
    fun `apply moves the apps and renumbers their slots`() {
        fun r(k: String, slot: Int) = Ranked(Cand(k), 0.2, null, slot)
        val row = Row(listOf(r("a", 1), r("b", 2), r("c", 3), r("x", 4)), emptyList())
        val out = SlotAssigner.apply(row, mapOf("c" to 0, "a" to 1, "x" to 3))
        assertEquals(listOf("c", "a", "b", "x"), out.keys)
        assertEquals(listOf(1, 2, 3, 4), out.slots.map { it!!.slot })
    }

    @Test
    fun `usual slot is the one shown most`() {
        val u = SlotAssigner.usual(listOf(Triple("a", 1, 5), Triple("a", 3, 9), Triple("b", 2, 4), Triple("b", 4, 4)))
        assertEquals(mapOf("a" to 2, "b" to 1), u)
    }

    // ---------------------------------------------------------------- bounce detection

    @Test
    fun `a quick return is a bounce, a real use isn't`() {
        assertTrue(Bounce.isBounce(1_000, 3_500))
        assertTrue(Bounce.isBounce(1_000, 4_000))
        assertFalse(Bounce.isBounce(1_000, 4_001))
        assertFalse(Bounce.isBounce(5_000, 4_000))
    }

    @Test
    fun `bounce rate per slot`() {
        val r = Bounce.ratePerSlot(rowLaunchSlots = listOf(1, 1, 1, 1, 2, 2, 3), bounceSlots = listOf(1, 1, 3))
        assertEquals(mapOf(1 to 0.5, 2 to 0.0, 3 to 1.0), r)
    }

}
