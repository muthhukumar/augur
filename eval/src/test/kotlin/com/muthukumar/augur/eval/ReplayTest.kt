package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Rung
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random

class ReplayTest {
    private val zone = ZoneOffset.UTC
    private val day = 24 * 3_600_000L

    /**
     * Six weeks of synthetic use with real structure: a morning app at home, a work app at the
     * office, chains (mail → calendar), evening apps, plus noise. Seeded, so always the same.
     */
    private fun synthetic(seed: Int = 7, weeks: Int = 6): ReplayData {
        val rnd = Random(seed)
        val start = LocalDateTime.of(2026, 10, 5, 0, 0).toInstant(zone).toEpochMilli() // a Monday
        val launches = ArrayList<RLaunch>()
        val contexts = HashMap<Long, RContext>()
        var id = 1L
        var session = 1L
        val noise = listOf("n1", "n2", "n3", "n4", "n5", "n6", "n7", "n8")
        for (d in 0 until weeks * 7) {
            val weekend = d % 7 >= 5
            for (hour in listOf(7, 9, 11, 13, 16, 19, 22)) {
                if (rnd.nextDouble() < 0.15) continue
                val place = when { weekend -> 1L; hour in 9..16 -> 2L; else -> 1L }
                contexts[session] = RContext(place, if (hour == 9 && !weekend) "VEHICLE" else "STILL", hour == 9, hour == 22)
                var ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 40 * 60_000)
                val seq = when {
                    hour == 7 -> listOf("news", "weather")
                    hour == 9 && !weekend -> listOf("music")
                    hour in 11..16 && !weekend -> listOf("mail", "calendar")
                    hour == 22 -> listOf("reader")
                    else -> listOf("chat")
                } + (if (rnd.nextDouble() < 0.5) listOf(noise[rnd.nextInt(noise.size)]) else emptyList())
                for (pkg in seq) {
                    launches += RLaunch(id++, ts, pkg, session, rnd.nextDouble() < 0.8)
                    ts += rnd.nextLong(30_000, 300_000)
                }
                session++
            }
        }
        return ReplayData(launches, contexts)
    }

    private fun lastWeek(data: ReplayData) = Window.endingAt(data.launches.last().ts, 7 * day)

    @Test
    fun `replay is deterministic - same data and configuration give identical results`() {
        val data = synthetic()
        val a = ReplayRun(ReplayHarness(zone)).run(data, lastWeek(data))
        // Same rows, fed in a different order.
        val shuffled = ReplayData(data.launches.shuffled(Random(1)), data.contexts)
        val b = ReplayRun(ReplayHarness(zone)).run(shuffled, lastWeek(shuffled))
        assertEquals(a, b)
        fun bits(r: ReplayReport) = r.rows.map { listOf(it.label, it.scope, it.metrics.n, it.metrics.top1.toRawBits(), it.metrics.top4.toRawBits(), it.metrics.mrr.toRawBits()) }
        assertEquals(bits(a), bits(b))
        assertEquals(11, a.rows.size) // 5 HOME (L1, L2 off: no tuned row) + 6 ALL
    }

    @Test
    fun `leakage - deleting every event after the evaluation point changes nothing`() {
        val data = synthetic()
        val window = lastWeek(data)
        val harness = ReplayHarness(zone)
        val full = harness.collect(data, window, Scope.ALL)
        val config = com.muthukumar.augur.eval.Config.Blend(setOf(Rung.L0, Rung.L1, Rung.L2))
        // Every 10th evaluation point: cut the log right after it and re-rank it.
        for (k in full.indices step 10) {
            val cut = data.launches.indexOfFirst { it.id == full[k].launchId }
            val truncated = ReplayData(data.launches.subList(0, cut + 1), data.contexts)
            val again = harness.collect(truncated, window, Scope.ALL)
            assertEquals(k + 1, again.size)
            for (c in listOf(config, Config.Blend(setOf(Rung.L0)), Config.Recent, Config.Frequent)) {
                assertEquals(harness.rank(full[k], c), harness.rank(again[k], c), "point $k, ${c.label}")
            }
            for (r in ReplayHarness.SCORED_RUNGS) {
                assertTrue(full[k].logProbs.getValue(r).contentEquals(again[k].logProbs.getValue(r)), "point $k, $r")
            }
        }
        // And the whole run: the log cut at the window's end gives the same report.
        val endCut = ReplayData(data.launches.filter { it.ts <= window.end }, data.contexts)
        assertEquals(ReplayRun(harness).run(data, window), ReplayRun(harness).run(endCut, window))
    }

    @Test
    fun `replay finds the structure - context rungs beat L0 alone on patterned data`() {
        val data = synthetic()
        val report = ReplayRun(ReplayHarness(zone)).run(data, lastWeek(data))
        val home = report.rows.filter { it.scope == Scope.HOME }.associateBy { it.label }
        val l0 = home.getValue("L0").metrics
        val l012 = home.getValue("L0+L1+L2").metrics
        println(format(report, zone))
        assertTrue(l012.top4 > l0.top4, "L0+L1+L2 ${l012.top4} vs L0 ${l0.top4}")
        assertTrue(home.keys.containsAll(listOf("L0", "L0+L1", "L0+L1+L2", "RECENT", "FREQUENT")))
    }

    @Test
    fun `FlagController applies the +2 point rule with 300 launches`() {
        val top4 = mapOf(setOf(Rung.L0) to 50.0, setOf(Rung.L0, Rung.L1) to 52.0, setOf(Rung.L0, Rung.L1, Rung.L2) to 53.9)
        val eval = { s: Set<Rung> -> Metrics(0.0, top4.getValue(s), 0.0, 300) }
        val fc = FlagController()

        val (on, reasons) = fc.decide(300, eval)
        assertEquals(setOf(Rung.L0, Rung.L1), on) // L1 +2.0 → on; L2 +1.9 over L0+L1 → off
        assertTrue(reasons.single { it.rung == Rung.L2 }.reason.contains("+1.9 points"))

        val (few, why) = fc.decide(299, eval)
        assertEquals(setOf(Rung.L0), few)
        assertTrue(why.last().reason.startsWith("Needs 300"))

        val (forced, r2) = fc.decide(299, eval, overrides = mapOf(Rung.L2 to true))
        assertEquals(setOf(Rung.L0, Rung.L2), forced)
        assertTrue(r2.last().overridden)
        assertFalse(r2[1].overridden)
    }

    @Test
    fun `CLI reads an exported database and matches the in-memory replay`() {
        val data = synthetic(weeks = 3)
        val file = kotlin.io.path.createTempFile("augur", ".db").toFile().apply { deleteOnExit() }
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
            c.createStatement().use { st ->
                st.execute("CREATE TABLE Launch (id INTEGER PRIMARY KEY, ts INTEGER, pkg TEXT, shortcutId TEXT, source TEXT, slot INTEGER, screenOnId INTEGER, homeOriginated INTEGER)")
                st.execute("CREATE TABLE ScreenOn (id INTEGER PRIMARY KEY, ts INTEGER, unlockTs INTEGER, homeShownTs INTEGER, contextId INTEGER, experimentArm TEXT)")
                st.execute("CREATE TABLE ContextSnapshot (id INTEGER PRIMARY KEY, ts INTEGER, hourOfWeek INTEGER, isWeekend INTEGER, placeId INTEGER, motion TEXT, headphones INTEGER, charging INTEGER, ringer INTEGER, prevPkg TEXT, modeId INTEGER)")
            }
            c.prepareStatement("INSERT INTO Launch VALUES (?, ?, ?, NULL, 'OTHER', NULL, ?, ?)").use { ps ->
                for (l in data.launches) { ps.setLong(1, l.id); ps.setLong(2, l.ts); ps.setString(3, l.pkg); ps.setLong(4, l.screenOnId); ps.setInt(5, if (l.homeOriginated) 1 else 0); ps.executeUpdate() }
            }
            for ((sid, ctx) in data.contexts) {
                c.createStatement().use { st ->
                    st.execute("INSERT INTO ContextSnapshot VALUES ($sid, 0, 0, 0, ${ctx.placeId ?: "NULL"}, '${ctx.motion}', ${if (ctx.headphones) 1 else 0}, ${if (ctx.charging) 1 else 0}, -1, NULL, NULL)")
                    st.execute("INSERT INTO ScreenOn VALUES ($sid, 0, NULL, NULL, $sid, NULL)")
                }
            }
            val read = SqliteSource.read(c)
            assertEquals(data.launches, read.launches)
            assertEquals(data.contexts, read.contexts)
            assertTrue(SqliteSource.latestPhoneRun(c).isEmpty())
            // Launches of non-launch packages (System UI) are skipped, as on the phone.
            c.createStatement().use { st ->
                st.execute("CREATE TABLE NonLaunchPackage (pkg TEXT PRIMARY KEY, firstSeenTs INTEGER)")
                st.execute("INSERT INTO NonLaunchPackage VALUES ('chat', 0)")
            }
            assertEquals(data.launches.filter { it.pkg != "chat" }, SqliteSource.read(c).launches)
        }
    }
}
