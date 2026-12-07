package com.muthukumar.augur.engine

/**
 * Tile prediction (launcher step 4): which built-in actions (flashlight, lock, DND, …) home offers
 * as quick actions.
 *
 * The candidates are the tiles plus one [APP] candidate that stands for "opens an app from home".
 * Every home app launch counts for [APP] and every tile use for its tile, through the same L0–L2
 * machinery as apps. So a tile's `p` reads as "the chance the next thing you do from home is this
 * tile".
 *
 * Its counts are its own: tile uses never enter the app count tables, L1's prev, replay or the
 * hit-rate metrics, so the app row ranks exactly as before.
 */
class TileModel(halfLifeMs: Long = Counts.DEFAULT_HALF_LIFE_MS) {
    val engine = Engine(Counts(halfLifeMs))

    /** A home app launch. [ctx]'s prevPkg is the previous app launched in this screen session. */
    fun onApp(ctx: Ctx) = engine.onLaunch(ctx, APP_CAND)

    fun onTile(tile: String, ctx: Ctx) = engine.onLaunch(ctx, cand(tile))

    /** Every tile in [tiles], ranked, with [APP] taken out. `p` is still over tiles + APP. */
    fun rank(ctx: Ctx, tiles: List<String>): List<Ranked> {
        if (tiles.isEmpty()) return emptyList()
        val cands = tiles.map(::cand) + APP_CAND
        return engine.rank(ctx, cands, RUNGS, POOLED).filter { it.cand.key != APP }
    }

    /**
     * The quick actions home offers: the tiles you have used lately, the best for this moment first,
     * topped up with the [usual] ones for the time of day. There is always something to tap: an
     * action that only shows up after you've used it often is never used often enough to show up.
     */
    fun quick(ctx: Ctx, tiles: List<String>, max: Int = QUICK_MAX): List<Ranked> {
        val ranked = rank(ctx, tiles)
        val used = ranked.filter { engine.counts.decayedAt(it.cand.key, ctx.ts) >= USED_MIN }
        val byKey = ranked.associateBy { it.cand.key }
        val topUp = usual(ctx).mapNotNull { byKey[key(it)] }
            .filter { r -> used.none { it.cand.key == r.cand.key } }
            .map { it.copy(reason = null) } // not there because of anything you did
        return (used + topUp).take(max)
    }

    companion object {
        const val APP = "__app__"
        const val PKG = "tile"
        /** Quick actions shown as icons inside the search bar. */
        const val QUICK_MAX = 3
        /** …and as labelled chips above the row, when the search bar isn't holding them. */
        const val CHIP_MAX = 2
        /** Decayed uses a tile needs to count as one of yours: one use in the last two half-lives. */
        const val USED_MIN = 0.25

        /** The actions worth having at hand at [ctx]'s time of day before there is anything to learn from. */
        fun usual(ctx: Ctx): List<String> {
            val hour = ctx.hourOfWeek % 24
            val byTime = when {
                hour >= 21 || hour < 6 -> listOf("flashlight", "alarm", "dnd")
                hour < 11 -> listOf("calendar", "timer", "dnd")
                else -> listOf("timer", "dnd", "calendar")
            }
            val first = if (ctx.headphones) listOf("now_playing") else emptyList()
            return (first + byTime + listOf("flashlight", "timer", "dnd", "alarm")).distinct()
        }
        /** L0–L2; L3, L4 and the boost are app-row policies. */
        val RUNGS = setOf(Rung.L0, Rung.L1, Rung.L2)

        /**
         * The default weights divided by their sum, so the blend is a geometric mean of the rungs'
         * distributions rather than their product. Same order; but a product of three distributions
         * that agree is far sharper than any of them (a tile used once per 4 home actions came out at
         * p ≈ 0.03), and the strip's τ needs a p that means what it says.
         */
        val POOLED: Weights = RUNGS.sumOf { Weights.DEFAULT[it] }.let { total -> Weights(RUNGS.associateWith { Weights.DEFAULT[it] / total }) }
        private val APP_CAND = Cand(APP)

        fun cand(tile: String) = Cand(PKG, tile)
        fun key(tile: String) = "$PKG/$tile"
        /** The tile id in a `tile/<id>` key, or null for any other key. */
        fun tileOf(key: String): String? = key.takeIf { it.startsWith("$PKG/") }?.removePrefix("$PKG/")
    }
}
