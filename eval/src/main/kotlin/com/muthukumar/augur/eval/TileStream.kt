package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.TileModel
import java.time.ZoneId

/** One `TileUse` row. */
data class RTile(val id: Long, val ts: Long, val tile: String, val screenOnId: Long)

/**
 * Feeds launches and tile uses to a [TileModel] in time order.
 *
 * - A home app launch counts for [TileModel.APP]; a tile use for its tile; other launches only move `prev`.
 * - `prev` is the previous app launched in the screen session (any source), as for the app row.
 * - A launch and a tile use with the same ts: the launch goes first.
 */
class TileStream(private val zone: ZoneId) {
    val model = TileModel()
    private val prev = HashMap<Long, String>()

    /** [contexts] must cover the sessions in [launches] and [tiles]. */
    fun feed(launches: List<RLaunch>, tiles: List<RTile>, contexts: Map<Long, RContext>) {
        val events = launches.map { Event(it.ts, 0, it.id, it, null) } + tiles.map { Event(it.ts, 1, it.id, null, it) }
        for (e in events.sortedWith(compareBy<Event> { it.ts }.thenBy { it.kind }.thenBy { it.id })) {
            val session = e.launch?.screenOnId ?: e.tile!!.screenOnId
            val home = e.tile != null || e.launch!!.homeOriginated
            if (home) {
                val ctx = ctx(e.ts, contexts[session], prev[session])
                if (e.tile != null) model.onTile(e.tile.tile, ctx) else model.onApp(ctx)
            }
            e.launch?.let { prev[session] = it.pkg }
        }
    }

    private fun ctx(ts: Long, c: RContext?, prevPkg: String?) = Ctx(
        ts = ts,
        hourOfWeek = HourOfWeek.of(ts, zone),
        isWeekend = HourOfWeek.isWeekend(ts, zone),
        placeId = c?.placeId,
        motion = c?.motion ?: "UNKNOWN",
        headphones = c?.headphones ?: false,
        charging = c?.charging ?: false,
        prevPkg = prevPkg,
    )

    private class Event(val ts: Long, val kind: Int, val id: Long, val launch: RLaunch?, val tile: RTile?)
}
