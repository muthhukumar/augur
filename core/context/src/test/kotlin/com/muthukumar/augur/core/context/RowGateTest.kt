package com.muthukumar.augur.core.context

import android.content.ComponentName
import android.os.Process
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Ranked
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class RowGateTest {
    private val t0 = Instant.parse("2026-11-24T09:30:00Z").toEpochMilli()
    private val snapshot = ContextSnapshot(0, t0, HourOfWeek.of(t0, ZoneOffset.UTC), false, 7L, Motion.STILL, false, false, 2, null, null)

    private fun entry(pkg: String, slot: Int) =
        RowEntry(Ranked(Cand(pkg), .2, null, slot), AppEntry(pkg, pkg, ComponentName(pkg, "$pkg.Main"), Process.myUserHandle(), 0L), null, null)

    private fun row(vararg keys: String?, more: List<String> = emptyList()) = LiveRow(
        slots = keys.mapIndexed { i, k -> k?.let { entry(it, i + 1) } }, more = more.mapIndexed { i, k -> entry(k, keys.size + i + 1) },
        p = emptyMap(), widgets = emptyList(), ctx = snapshot.toCtx(), snapshot = snapshot, placeName = null,
    )

    private fun gate(now: () -> Long = { t0 }, beforeRefine: suspend () -> Unit = {}, ranking: () -> LiveRow) =
        RowGate(CoroutineScope(Dispatchers.Unconfined), now, prepare = { { ranking() } }, beforeRefine)

    @Test fun `the row shows the moment home came back to, and then stays still`() {
        var clock = t0
        var ranking = row("a", "b", "c", null)
        var read = CompletableDeferred<Unit>()
        val gate = gate({ clock }, { read.await() }) { ranking }

        gate.onHidden()
        ranking = row("d", "b", "c", "e")
        gate.onShown()
        assertEquals(listOf("d", "b", "c", "e"), gate.row.value!!.keys)

        // A better ranking 600 ms later is too late for the screen, but search uses it.
        clock += 600
        ranking = row("x", "y", "z", "w")
        read.complete(Unit)
        assertEquals(listOf("d", "b", "c", "e"), gate.row.value!!.keys)
        assertEquals(listOf("x", "y", "z", "w"), gate.latest!!.keys)

        // In time, but home was touched.
        read = CompletableDeferred()
        gate.onHidden()
        gate.onShown()
        gate.onTouch()
        ranking = row("a", "b", "c", null)
        read.complete(Unit)
        assertEquals(listOf("x", "y", "z", "w"), gate.row.value!!.keys)

        // In time and untouched.
        read = CompletableDeferred()
        gate.onHidden()
        gate.onShown()
        clock += 100
        ranking = row("a", "q", "c", null)
        read.complete(Unit)
        assertEquals(listOf("a", "q", "c", null), gate.row.value!!.keys)
    }

    @Test fun `what stays in the row stays where it is on the second look`() {
        var ranking = row("a", "b", "c", "d")
        val gate = gate(beforeRefine = { ranking = row("d", "a", "x", "b") }) { ranking }
        gate.onHidden()
        gate.onShown()
        assertEquals("only c left, and x takes its slot", listOf("a", "b", "x", "d"), gate.row.value!!.keys)
        assertEquals(listOf(1, 2, 3, 4), gate.row.value!!.slots.map { it!!.slot })
    }

    @Test fun `after an unlock nothing changes under his eyes`() {
        var ranking = row("a", "b", "c", "d")
        val gate = gate(beforeRefine = { ranking = row("x", "a", "b", "c") }) { ranking }
        gate.onHidden()
        gate.onShown(unlocked = true)
        assertEquals(listOf("a", "b", "c", "d"), gate.row.value!!.keys)
        assertEquals("search knows better", listOf("x", "a", "b", "c"), gate.latest!!.keys)
    }

    @Test fun `a log that is being read when home shows doesn't leave the row empty`() {
        var busy = 3 // read by one after the other
        val gate = RowGate(CoroutineScope(Dispatchers.Unconfined), { t0 }, prepare = { { row("a").takeIf { busy == 0 } } }, settle = { busy-- })
        gate.onShown()
        assertEquals(listOf("a"), gate.row.value?.keys)
    }

    @Test fun `a correction empties only its own slot`() {
        val gate = gate { row("a", "b", "c", "d") }
        gate.onShown()
        gate.clear("b")
        assertEquals(listOf("a", null, "c", "d"), gate.row.value!!.keys)
    }

    @Test fun `an app opened and left at once, again, gives its slot to the next one`() {
        val never = CompletableDeferred<Unit>()
        val gate = gate(beforeRefine = { never.await() }) { row("a", "b", "c", "d", more = listOf("e", "f")) }
        gate.onHidden()
        gate.onShown(bounced = "b")
        assertEquals(listOf("a", "e", "c", "d"), gate.row.value!!.keys)
        assertEquals(2, gate.row.value!!.slots[1]!!.slot)
        gate.onHidden()
        gate.onShown(bounced = "zz") // not in the row
        assertEquals(listOf("a", "b", "c", "d"), gate.row.value!!.keys)
    }

    @Test fun `the second pass fills that slot too`() {
        var ranking = row("a", "b", "c", "d", more = listOf("e"))
        val gate = gate(beforeRefine = { ranking = row(null, "b", "c", "d", more = listOf("f", "g")) }) { ranking }
        gate.onHidden()
        gate.onShown(bounced = "a")
        assertEquals(listOf("f", "b", "c", "d"), gate.row.value!!.keys)
    }

    @Test fun `a row that just got bigger fills up from what is behind it`() {
        val r = row("a", null, "c", "d", more = listOf("e", "f"))
        val bigger = r.fitted(8)
        assertEquals(listOf("a", null, "c", "d", "e", "f", null, null), bigger.keys)
        assertEquals(listOf(5, 6), listOf(bigger.slots[4]!!.slot, bigger.slots[5]!!.slot))
        val smaller = r.fitted(3)
        assertEquals(listOf("a", null, "c"), smaller.keys)
        assertEquals(listOf("d", "e", "f"), smaller.more.map { it.key })
    }
}
