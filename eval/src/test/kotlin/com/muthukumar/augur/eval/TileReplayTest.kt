package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.TileModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random

class TileReplayTest {
    private val zone = ZoneOffset.UTC
    private val day = 24 * 3_600_000L
    private val start = LocalDateTime.of(2026, 10, 5, 0, 0).toInstant(zone).toEpochMilli() // a Monday
    private val catalog = listOf("flashlight", "lock", "dnd", "timer", "alarm", "wifi")

    /**
     * Four weeks: apps through the day; at 23:00 at home the flashlight after the reader app (most
     * nights), and Do Not Disturb at 09:00 in the office on weekdays. [randomTiles] instead uses
     * tiles at random hours and places.
     */
    private fun history(randomTiles: Boolean = false, seed: Int = 3): Pair<ReplayData, List<RTile>> {
        val rnd = Random(seed)
        val launches = ArrayList<RLaunch>()
        val tiles = ArrayList<RTile>()
        val contexts = HashMap<Long, RContext>()
        var id = 1L
        var session = 1L
        for (d in 0 until 28) {
            val weekday = d % 7 < 5
            for (hour in listOf(7, 9, 12, 15, 19, 23)) {
                val place = if (weekday && hour in 9..15) 2L else 1L
                contexts[session] = RContext(place, "STILL", false, hour == 23)
                var ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 20 * 60_000)
                val apps = when (hour) { 7 -> listOf("news"); 23 -> listOf("reader"); else -> listOf("mail", "chat").shuffled(rnd).take(1 + rnd.nextInt(2)) }
                for (pkg in apps) {
                    launches += RLaunch(id++, ts, pkg, session, true)
                    ts += rnd.nextLong(30_000, 120_000)
                }
                val tile = when {
                    randomTiles -> if (rnd.nextDouble() < 0.25) catalog[rnd.nextInt(catalog.size)] else null
                    hour == 23 && rnd.nextDouble() < 0.85 -> "flashlight"
                    hour == 9 && weekday && rnd.nextDouble() < 0.8 -> "dnd"
                    else -> null
                }
                if (tile != null) tiles += RTile(id++, ts, tile, session)
                session++
            }
        }
        return ReplayData(launches, contexts) to tiles
    }

    private val lastWeek = Window(start + 21 * day, start + 28 * day)

    @Test fun routineTilesAreAmongTheQuickActions() {
        val (data, tiles) = history()
        val r = TileReplay(zone).run(data, tiles, catalog, lastWeek)
        println("routine: $r hit=${r.hitRate} → ${TileReplay.summary(r)}")
        assertTrue(r.uses >= 8, "uses ${r.uses}")
        assertTrue(r.hitRate >= 0.9, "hit rate ${r.hitRate}")
    }

    @Test fun noTileUsesSaysSo() {
        val (data, _) = history()
        val r = TileReplay(zone).run(data, emptyList(), catalog, lastWeek)
        assertEquals(0, r.uses)
        assertEquals("No actions used last week.", TileReplay.summary(r))
    }

    @Test fun firstUseIsNeverAHit() {
        // Leakage check: a tile that is no time of day's usual one, used for the first time, can't
        // have been offered before it.
        val (data, _) = history()
        val first = RTile(9_999, start + 22 * day + 23 * 3_600_000L + 30 * 60_000, "wifi", 1)
        val r = TileReplay(zone).run(data, listOf(first), catalog, lastWeek)
        assertEquals(1, r.uses)
        assertEquals(0, r.hits)
    }

    @Test fun quickActionsFollowContextLive() {
        // The same stream, then a live ranking: the flashlight at 23:00 at home, DND at 09:00 at work.
        val (data, tiles) = history()
        val stream = TileStream(zone)
        stream.feed(data.launches, tiles, data.contexts)
        val night = start + 28 * day + 23 * 3_600_000L
        val morning = start + 29 * day + 9 * 3_600_000L
        fun ctx(ts: Long, place: Long, prev: String?) = Ctx(ts, HourOfWeek.of(ts, zone), HourOfWeek.isWeekend(ts, zone), place, "STILL", false, false, prev)
        val atNight = stream.model.quick(ctx(night, 1, "reader"), catalog).map { TileModel.tileOf(it.cand.key) }
        val atWork = stream.model.quick(ctx(morning, 2, "mail"), catalog).map { TileModel.tileOf(it.cand.key) }
        assertEquals("flashlight", atNight.firstOrNull(), "night $atNight")
        assertEquals("dnd", atWork.firstOrNull(), "work $atWork")
        assertTrue(atNight.size <= TileModel.QUICK_MAX)
    }
}
