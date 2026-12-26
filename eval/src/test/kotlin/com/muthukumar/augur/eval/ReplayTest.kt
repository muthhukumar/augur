package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.RankerModel
import com.muthukumar.augur.engine.RankerTrainer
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
    private val harness = ReplayHarness(zone)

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
                contexts[session] = RContext(place, "STILL", hour == 9, hour == 22)
                var ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 40 * 60_000)
                val seq = when {
                    hour == 7 -> listOf("news", "weather")
                    hour == 9 && !weekend -> listOf("music")
                    hour in 11..16 && !weekend -> listOf("mail", "calendar")
                    hour == 22 -> listOf("reader")
                    else -> listOf("chat")
                } + (if (rnd.nextDouble() < 0.5) listOf(noise[rnd.nextInt(noise.size)]) else emptyList())
                for (pkg in seq) {
                    val home = rnd.nextDouble() < 0.8
                    launches += RLaunch(id++, ts, pkg, session, home, source = if (home) "PREDICTION_ROW" else "OTHER")
                    ts += rnd.nextLong(30_000, 300_000)
                }
                session++
            }
        }
        return ReplayData(launches, contexts)
    }

    private fun lastWeek(data: ReplayData) = Window.endingAt(data.launches.last().ts, 7 * day)

    @Test
    fun `replay is deterministic, whatever order the rows come in`() {
        val data = synthetic()
        val shuffled = ReplayData(data.launches.shuffled(Random(1)), data.contexts)
        assertEquals(ReplayRun(harness).run(data, lastWeek(data), 4), ReplayRun(harness).run(shuffled, lastWeek(shuffled), 4))
    }

    @Test
    fun `leakage - deleting every launch after the evaluated one changes nothing`() {
        val data = synthetic()
        val window = lastWeek(data)
        val full = harness.points(data, window.start, window.end)
        val model = RankerTrainer.train(harness.points(data, 0, window.start - 1).map { it.toChoice() })
        for (k in full.indices step 10) {
            val cut = data.launches.indexOfFirst { it.id == full[k].launchId }
            val again = harness.points(ReplayData(data.launches.subList(0, cut + 1), data.contexts), window.start, window.end)
            assertEquals(k + 1, again.size)
            assertEquals(full[k].keys, again[k].keys)
            for (i in full[k].keys.indices) assertTrue(full[k].signals[i].contentEquals(again[k].signals[i]), "point $k, ${full[k].keys[i]}")
            assertEquals(harness.rank(full[k], model), harness.rank(again[k], model))
            assertEquals(harness.rank(full[k], null), harness.rank(again[k], null))
        }
        val endCut = ReplayData(data.launches.filter { it.ts <= window.end }, data.contexts)
        assertEquals(ReplayRun(harness).run(data, window, 4), ReplayRun(harness).run(endCut, window, 4))
    }

    @Test
    fun `what it learned beats habit alone on patterned days`() {
        val data = synthetic()
        val r = ReplayRun(harness).run(data, lastWeek(data), 4)
        val learned = r.metrics(ReplayRun.LEARNED)
        val habit = r.metrics(ReplayRun.HABIT)
        assertTrue(learned.onRow > habit.onRow && learned.mrr > habit.mrr, "$learned vs $habit")
        assertTrue(learned.rest!! > habit.rest!!)
        assertTrue(r.trainedOn > 100)
    }

    @Test
    fun `only launches you looked for on home are scored, among the apps the row could show`() {
        val t = LocalDateTime.of(2026, 10, 5, 9, 0).toInstant(zone).toEpochMilli()
        val min = 60_000L
        val launches = listOf(
            RLaunch(1, t, "phone", 1, true, source = "DOCK"),
            RLaunch(2, t + min, "mail", 1, true, source = "PREDICTION_ROW"),
            RLaunch(3, t + 2 * min, "browser", 1, false, source = "OTHER"),
            RLaunch(4, t + 3 * min, "maps", 1, true, source = "ONGOING"),
            RLaunch(5, t + 4 * min, "bank", 1, true, source = "SEARCH"),
            // The phone left the dock: opened from the row now, so the row can show it again.
            RLaunch(6, t + 5 * min, "phone", 1, true, source = "PREDICTION_ROW"),
            RLaunch(7, t + 6 * min, "mail", 1, true, source = "PREDICTION_ROW"),
        )
        val points = harness.points(ReplayData(launches, mapOf(1L to RContext(null, "STILL", false, false))), t, t + day)
        assertEquals(listOf(2L, 5L, 6L, 7L), points.map { it.launchId })
        assertEquals(listOf("mail"), points[0].keys)
        assertEquals(listOf("bank", "browser", "mail", "maps"), points[1].keys) // docked: not a candidate
        assertTrue("phone" in points[3].keys)
    }

    @Test
    fun `the favourite app is left out of the rest`() {
        val data = synthetic()
        val points = harness.points(data, lastWeek(data).start, lastWeek(data).end)
        val m = harness.evaluate(points, null, 4)
        val favourite = points.groupingBy { it.keys[it.target] }.eachCount().maxBy { it.value }.key
        val others = points.filter { it.keys[it.target] != favourite }
        assertEquals(100.0 * others.count { harness.rank(it, null) <= 4 } / others.size, m.rest!!, 1e-9)
    }

    @Test
    fun `habit takes over only when it is clearly better and there is enough to tell`() {
        // Opened at random: nothing to learn beyond habit, so a learned ranker can't lose by much.
        val rnd = Random(9)
        val start = LocalDateTime.of(2026, 10, 5, 0, 0).toInstant(zone).toEpochMilli()
        val random = ReplayData(List(1_500) { RLaunch(it + 1L, start + it * 40 * 60_000L, "app${rnd.nextInt(12)}", it.toLong(), true) }, emptyMap())
        val w = Window.endingAt(random.launches.last().ts, 7 * day)
        // An upside-down prior that the few launches before the window can't correct.
        val upsideDown = RankerModel(RankerModel.SHIPPED.weights.map { it * -50 }.toDoubleArray())
        val short = ReplayData(random.launches.filter { it.ts >= w.start - day }, emptyMap())
        val lost = ReplayRun(harness).run(short, w, 4, prior = upsideDown)
        assertTrue(lost.habitOnly, lost.reason)
        assertTrue(lost.reason.startsWith("Habit alone"))

        val few = ReplayData(random.launches.takeLast(60), emptyMap())
        val undecided = ReplayRun(harness).run(few, Window.endingAt(few.launches.last().ts, 7 * day), 4, prior = upsideDown)
        assertFalse(undecided.habitOnly)
        assertTrue(undecided.reason.startsWith("Checked weekly from 100"))
    }

    @Test
    fun `a person opened on Sunday nights is ready then`() {
        // "wa/amma" (a conversation shortcut, launched through Augur) every Sunday 21:00; eight
        // other apps at random through the week.
        val start = LocalDateTime.of(2026, 10, 5, 0, 0).toInstant(zone).toEpochMilli()
        val launches = ArrayList<RLaunch>()
        var id = 1L
        val rnd = Random(3)
        val others = listOf("wa", "mail", "news", "chat", "maps", "music", "bank", "photos")
        for (d in 0 until 42) for (hour in listOf(9, 13, 21)) {
            val ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 20 * 60_000)
            val (pkg, sc) = if (d % 7 == 6 && hour == 21) "wa" to "amma" else others[rnd.nextInt(others.size)] to null
            launches += RLaunch(id, ts, pkg, id, true, shortcutId = sc)
            id++
        }
        val data = ReplayData(launches, emptyMap())
        val points = harness.points(data, 0, Long.MAX_VALUE)
        val end = lastWeek(data).start
        val model = RankerTrainer.train(points.filter { it.ts < end }.map { it.toChoice() })
        val sunday = points.last { it.keys[it.target] == "wa/amma" }
        assertTrue(harness.rank(sunday, model) <= 5, "Amma ranks ${harness.rank(sunday, model)} on Sunday night")
        assertTrue(harness.rank(sunday, model) < harness.rank(sunday, null), "habit alone: ${harness.rank(sunday, null)}")
    }

    @Test
    fun `the CLI reads an exported database and gets the same rows`() {
        val data = synthetic(weeks = 3)
        val file = kotlin.io.path.createTempFile("augur", ".db").toFile().apply { deleteOnExit() }
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
            c.createStatement().use { st ->
                st.execute("CREATE TABLE Launch (id INTEGER PRIMARY KEY, ts INTEGER, pkg TEXT, shortcutId TEXT, source TEXT, slot INTEGER, screenOnId INTEGER, homeOriginated INTEGER)")
                st.execute("CREATE TABLE ScreenOn (id INTEGER PRIMARY KEY, ts INTEGER, contextId INTEGER, rowSize INTEGER)")
                st.execute("CREATE TABLE ContextSnapshot (id INTEGER PRIMARY KEY, placeId INTEGER, motion TEXT, headphones INTEGER, charging INTEGER)")
            }
            c.prepareStatement("INSERT INTO Launch VALUES (?, ?, ?, NULL, ?, NULL, ?, ?)").use { ps ->
                for (l in data.launches) { ps.setLong(1, l.id); ps.setLong(2, l.ts); ps.setString(3, l.pkg); ps.setString(4, l.source); ps.setLong(5, l.screenOnId); ps.setInt(6, if (l.homeOriginated) 1 else 0); ps.executeUpdate() }
            }
            for ((sid, ctx) in data.contexts) c.createStatement().use { st ->
                st.execute("INSERT INTO ContextSnapshot VALUES ($sid, ${ctx.placeId ?: "NULL"}, '${ctx.motion}', ${if (ctx.headphones) 1 else 0}, ${if (ctx.charging) 1 else 0})")
                st.execute("INSERT INTO ScreenOn VALUES ($sid, 0, $sid, 5)")
            }
            val read = SqliteSource.read(c)
            assertEquals(data.launches, read.launches)
            assertEquals(data.contexts, read.contexts)
            assertEquals(5, SqliteSource.rowSize(c))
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
