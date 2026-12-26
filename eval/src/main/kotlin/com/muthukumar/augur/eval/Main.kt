package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.RankerModel
import com.muthukumar.augur.engine.RankerTrainer
import com.muthukumar.augur.engine.Signal
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * The replay CLI, on a database exported from the phone (Settings → Data → Export):
 *
 *     ./gradlew :eval:run --args="--db augur.db [--holdout 7d] [--slots 5] [--zone Asia/Kolkata]"
 *
 * Replays the weeks at the end of the log one by one, each with a ranker trained only on what came
 * before it, then prints the weights fitted to everything (what `Signal.weight` ships). If the
 * database holds the phone's own replay, it re-runs that window and checks the numbers match.
 */
fun main(args: Array<String>) {
    val opts = args.toList().chunked(2).associate { it[0].removePrefix("--") to it.getOrElse(1) { "" } }
    val db = opts["db"] ?: usage("--db is required")
    if (!File(db).isFile) usage("no such file: $db")
    val holdoutMs = parseDuration(opts["holdout"] ?: "7d")
    val zone = opts["zone"]?.let(ZoneId::of) ?: ZoneId.systemDefault()

    DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
        val data = SqliteSource.read(conn)
        val slots = opts["slots"]?.toInt() ?: SqliteSource.rowSize(conn) ?: 4
        val end = data.launches.lastOrNull()?.ts ?: usage("no launches in $db")
        val firstWanted = data.launches.firstOrNull { it.wanted }?.ts ?: usage("no launches from home in $db")
        val harness = ReplayHarness(zone)
        val run = ReplayRun(harness)
        println("Augur replay · ${data.launches.size} launches · row of $slots · zone $zone")
        println("\n  %-13s %5s   %-21s %-21s %-21s".format("window from", "n", "on the row", "…without the favourite", "first in the row"))
        println("  %-13s %5s   %-21s %-21s %-21s".format("", "", "learned habit  gain", "learned habit  gain", "learned habit  gain"))
        val windows = generateSequence(Window.endingAt(end, holdoutMs)) { Window(it.start - holdoutMs, it.start - 1) }
            .takeWhile { it.start - firstWanted >= holdoutMs }.toList().reversed()
        val blank = RankerModel(DoubleArray(Signal.entries.size))
        for (w in windows) {
            val r = run.run(data, w, slots, prior = blank)
            val a = r.metrics(ReplayRun.LEARNED)
            val b = r.metrics(ReplayRun.HABIT)
            fun cell(x: Double?, y: Double?) = if (x == null || y == null) "–" else "%5.1f%% %5.1f%% %+5.1f".format(x, y, x - y)
            println("  %-13s %5d   %-21s %-21s %-21s".format(fmt(w.start, zone).take(10), a.n, cell(a.onRow, b.onRow), cell(a.rest, b.rest), cell(a.top1, b.top1)) + if (r.habitOnly) "  habit ranks" else "")
        }

        val all = harness.points(data, end - ReplayRun.TRAIN_WINDOW_MS, end)
        val fitted = RankerTrainer.train(all.map { it.toChoice() }, prior = blank)
        println("\nWeights fitted to all ${all.size} launches (shipped in brackets)")
        for (s in Signal.entries) println("  %-16s %7.4f  (%.4f)".format(s.name, fitted.weights[s.ordinal], s.weight))

        val phone = SqliteSource.latestPhoneRun(conn)
        if (phone.isEmpty()) return println("\nNo replay by this version of the phone app in the database; nothing to compare.")
        val w = phone.first().window
        val again = run.run(data, w, slots)
        println("\nPhone run ${fmt(phone.first().runTs, zone)}, window ${fmt(w.start, zone)} → ${fmt(w.end, zone)}")
        var differ = 0
        for (p in phone) {
            val m = again.rows.firstOrNull { it.label == p.label }?.metrics
            val same = m != null && m.n == p.metrics.n && abs(m.onRow - p.metrics.onRow) < 1e-9 && abs(m.mrr - p.metrics.mrr) < 1e-9
            if (!same) differ++
            println("  %-8s phone %.1f%% n=%d | here %s  %s".format(p.label, p.metrics.onRow, p.metrics.n, m?.let { "%.1f%% n=%d".format(it.onRow, it.n) } ?: "missing", if (same) "match" else "DIFF"))
        }
        if (differ > 0) exitProcess(1)
    }
}

private fun fmt(ts: Long, zone: ZoneId) = Instant.ofEpochMilli(ts).atZone(zone).toLocalDateTime().toString().replace('T', ' ').take(16)

private fun parseDuration(s: String): Long {
    val n = s.dropLast(1).toLongOrNull() ?: usage("bad duration: $s (use e.g. 7d or 48h)")
    return when (s.last()) {
        'd' -> n * 24 * 3_600_000
        'h' -> n * 3_600_000
        else -> usage("bad duration: $s (use e.g. 7d or 48h)")
    }
}

private fun usage(msg: String): Nothing {
    System.err.println("$msg\nusage: ./gradlew :eval:run --args=\"--db augur.db [--holdout 7d] [--slots 5] [--zone Area/City]\"")
    exitProcess(2)
}

/** A `ReplayResult` row the phone wrote. */
data class PhoneRow(val runTs: Long, val label: String, val metrics: Metrics, val window: Window)

/** Reads the raw tables from a plain (exported, decrypted) copy of `augur.db`. */
object SqliteSource {
    private fun hasTable(conn: Connection, name: String) = conn.createStatement().use { st ->
        st.executeQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = '$name'").use { it.next() }
    }

    fun read(conn: Connection): ReplayData {
        val launches = ArrayList<RLaunch>()
        // Same rule as the phone's LogDao.allLaunches: launches of non-launch packages don't count.
        val skip = if (hasTable(conn, "NonLaunchPackage")) " WHERE pkg NOT IN (SELECT pkg FROM NonLaunchPackage)" else ""
        conn.createStatement().use { st ->
            st.executeQuery("SELECT id, ts, pkg, screenOnId, homeOriginated, shortcutId, source FROM Launch$skip").use { r ->
                while (r.next()) launches += RLaunch(r.getLong(1), r.getLong(2), r.getString(3), r.getLong(4), r.getInt(5) != 0, r.getString(6), r.getString(7))
            }
        }
        val contexts = HashMap<Long, RContext>()
        conn.createStatement().use { st ->
            st.executeQuery(
                "SELECT s.id, c.placeId, c.motion, c.headphones, c.charging FROM ScreenOn s JOIN ContextSnapshot c ON c.id = s.contextId",
            ).use { r ->
                while (r.next()) {
                    val place = r.getLong(2).takeUnless { r.wasNull() }
                    contexts[r.getLong(1)] = RContext(place, r.getString(3), r.getInt(4) != 0, r.getInt(5) != 0)
                }
            }
        }
        return ReplayData(launches, contexts)
    }

    /** The row size of the latest screen session that logged one. */
    fun rowSize(conn: Connection): Int? = conn.createStatement().use { st ->
        runCatching { st.executeQuery("SELECT rowSize FROM ScreenOn WHERE rowSize > 0 ORDER BY id DESC LIMIT 1").use { if (it.next()) it.getInt(1) else null } }.getOrNull()
    }

    fun latestPhoneRun(conn: Connection): List<PhoneRow> {
        if (!hasTable(conn, "ReplayResult")) return emptyList()
        val labels = listOf(ReplayRun.LEARNED, ReplayRun.HABIT, ReplayRun.SHIPPED).joinToString { "'$it'" }
        val out = ArrayList<PhoneRow>()
        conn.createStatement().use { st ->
            st.executeQuery(
                "SELECT runTs, rung, top1, top4, mrr, nEvents, windowStart, windowEnd FROM ReplayResult " +
                    "WHERE rung IN ($labels) AND runTs = (SELECT MAX(runTs) FROM ReplayResult WHERE rung IN ($labels)) ORDER BY id",
            ).use { r ->
                while (r.next()) {
                    out += PhoneRow(r.getLong(1), r.getString(2), Metrics(r.getDouble(3), r.getDouble(4), null, r.getDouble(5), r.getInt(6)), Window(r.getLong(7), r.getLong(8)))
                }
            }
        }
        return out
    }
}
