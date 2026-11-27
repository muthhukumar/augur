package com.muthukumar.augur.core.data

import androidx.room.withTransaction
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.pow

/**
 * L0–L2 count updates for one launch. Live ingestion and [RebuildCountsUseCase] both go through
 * [apply], in `(ts, id)` order, so rebuilt counts equal live counts exactly.
 *
 * - L0 `AppCount`: `c ← c·2^(−Δt/H) + 1`, H = 7 days.
 * - L1 `TransitionCount`: prev → next, prev = the previous launch in the same screen session, or
 *   `__UNLOCK__` for the first.
 * - L2 `FeatureCount`: one count per feature value; the launch hour adds 1 and its neighbouring
 *   hours (±1 h) add 0.5. Key `n` holds n(a).
 */
class CountUpdater(private val zone: ZoneId, private val halfLifeMs: Long = DEFAULT_HALF_LIFE_MS) {

    suspend fun apply(dao: CountDao, launch: Launch, ctx: ContextSnapshot, prevPkg: String?) {
        val pkg = launch.pkg
        val old = dao.appCount(pkg)
        val decayed = if (old == null) 0.0 else old.decayedCount * 2.0.pow(-(launch.ts - old.lastTs).toDouble() / halfLifeMs)
        dao.upsertAppCount(AppCount(pkg, decayed + 1.0, launch.ts))

        dao.addTransition(prevPkg ?: TransitionCount.UNLOCK, pkg, 1.0)

        for ((key, delta) in features(launch.ts, ctx, prevPkg)) dao.addFeature(key, pkg, delta)
    }

    fun features(ts: Long, ctx: ContextSnapshot, prevPkg: String?): List<Pair<String, Double>> {
        val how = HourOfWeek.of(ts, zone)
        return listOf(
            "n" to 1.0,
            "how:$how" to 1.0,
            "how:${(how + 167) % 168}" to 0.5,
            "how:${(how + 1) % 168}" to 0.5,
            "weekend:${if (HourOfWeek.isWeekend(ts, zone)) 1 else 0}" to 1.0,
            "place:${ctx.placeId ?: "none"}" to 1.0,
            "motion:${ctx.motion.name}" to 1.0,
            "headphones:${if (ctx.headphones) 1 else 0}" to 1.0,
            "charging:${if (ctx.charging) 1 else 0}" to 1.0,
            "prev:${prevPkg ?: TransitionCount.UNLOCK}" to 1.0,
        )
    }

    companion object {
        const val DEFAULT_HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000
    }
}

/** Throws away the derived count tables and replays every `Launch` into them. */
class RebuildCountsUseCase @Inject constructor(
    private val db: AugurDatabase,
    private val updater: CountUpdater,
) {
    suspend operator fun invoke() = db.withTransaction {
        val counts = db.countDao()
        val log = db.logDao()
        counts.clearAppCounts()
        counts.clearTransitions()
        counts.clearFeatures()
        val screenOns = log.allScreenOns().associateBy { it.id }
        val contexts = log.allContexts().associateBy { it.id }
        val lastInSession = HashMap<Long, String>()
        for (launch in log.allLaunches()) {
            val ctx = contexts.getValue(screenOns.getValue(launch.screenOnId).contextId)
            updater.apply(counts, launch, ctx, lastInSession[launch.screenOnId])
            lastInSession[launch.screenOnId] = launch.pkg
        }
    }
}
