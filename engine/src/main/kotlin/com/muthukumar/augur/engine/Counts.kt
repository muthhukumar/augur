package com.muthukumar.augur.engine

import kotlin.math.pow

/** The L2 feature families and their key prefixes. */
enum class Family(val prefix: String) {
    HOUR("how:"), WEEKEND("weekend:"), PLACE("place:"), MOTION("motion:"),
    HEADPHONES("headphones:"), CHARGING("charging:"), PREV("prev:");

    companion object {
        fun of(key: String): Family? = entries.firstOrNull { key.startsWith(it.prefix) }
    }
}

/**
 * What one launch contributes to the counts. [hourOfWeek]/[isWeekend] are the launch's own time;
 * the rest come from its screen session's context.
 */
data class LaunchFeatures(
    val hourOfWeek: Int,
    val isWeekend: Boolean,
    val placeId: Long?,
    val motion: String,
    val headphones: Boolean,
    val charging: Boolean,
    val prevPkg: String?,
)

/** Feature keys. The database (`CountUpdater`) and the in-memory [Counts] both use these. */
object Features {
    const val N = "n"
    const val UNLOCK = "__UNLOCK__"

    /** L2 increments for one launch: its hour adds 1 and the neighbouring hours (±1 h) add 0.5. */
    fun forLaunch(f: LaunchFeatures): List<Pair<String, Double>> = listOf(
        N to 1.0,
        "how:${f.hourOfWeek}" to 1.0,
        "how:${(f.hourOfWeek + 167) % 168}" to 0.5,
        "how:${(f.hourOfWeek + 1) % 168}" to 0.5,
        weekend(f.isWeekend) to 1.0,
        place(f.placeId) to 1.0,
        "motion:${f.motion}" to 1.0,
        "headphones:${if (f.headphones) 1 else 0}" to 1.0,
        "charging:${if (f.charging) 1 else 0}" to 1.0,
        "prev:${f.prevPkg ?: UNLOCK}" to 1.0,
    )

    /** The one key per family that describes [ctx]. */
    fun forQuery(ctx: Ctx): List<String> = listOf(
        "how:${ctx.hourOfWeek}",
        weekend(ctx.isWeekend),
        place(ctx.placeId),
        "motion:${ctx.motion}",
        "headphones:${if (ctx.headphones) 1 else 0}",
        "charging:${if (ctx.charging) 1 else 0}",
        "prev:${ctx.prevPkg ?: UNLOCK}",
    )

    fun place(placeId: Long?) = "place:${placeId ?: "none"}"
    fun weekend(isWeekend: Boolean) = "weekend:${if (isWeekend) 1 else 0}"
}

/**
 * The L0–L2 count tables in memory: loaded from the database at process start (live) or built
 * by streaming launches (replay). Rungs read them; [apply] is the one update rule, the same one
 * `CountUpdater` writes to the database.
 */
class Counts(val halfLifeMs: Long = DEFAULT_HALF_LIFE_MS) {
    class App(var decayed: Double, var lastTs: Long)

    internal val apps = HashMap<String, App>()
    internal val transitions = HashMap<String, HashMap<String, Double>>()
    internal val features = HashMap<String, HashMap<String, Double>>()
    /** Σ over keys of each feature's count: L2's `p(f)` for explanations. */
    private val featureTotals = HashMap<String, Double>()
    /** Distinct place values seen, for L2's `|V_place|`. */
    internal val placeKeys = HashSet<String>()

    fun apply(key: String, ts: Long, f: LaunchFeatures) {
        val old = apps[key]
        if (old == null) {
            apps[key] = App(1.0, ts)
        } else {
            old.decayed = old.decayed * 2.0.pow(-(ts - old.lastTs).toDouble() / halfLifeMs) + 1.0
            old.lastTs = ts
        }
        addTransition(f.prevPkg ?: Features.UNLOCK, key, 1.0)
        for ((k, d) in Features.forLaunch(f)) addFeature(k, key, d)
    }

    fun loadApp(key: String, decayed: Double, lastTs: Long) { apps[key] = App(decayed, lastTs) }

    fun addTransition(prev: String, next: String, delta: Double) {
        val m = transitions.getOrPut(prev) { HashMap() }
        m[next] = (m[next] ?: 0.0) + delta
    }

    fun addFeature(featureKey: String, key: String, delta: Double) {
        val m = features.getOrPut(key) { HashMap() }
        m[featureKey] = (m[featureKey] ?: 0.0) + delta
        featureTotals[featureKey] = (featureTotals[featureKey] ?: 0.0) + delta
        if (featureKey.startsWith(Family.PLACE.prefix)) placeKeys += featureKey
    }

    /** `c_now`: the decayed count brought forward to [now]. */
    fun decayedAt(key: String, now: Long): Double {
        val a = apps[key] ?: return 0.0
        return a.decayed * 2.0.pow(-(now - a.lastTs).coerceAtLeast(0).toDouble() / halfLifeMs)
    }

    fun lastTs(key: String): Long? = apps[key]?.lastTs
    fun transition(prev: String, next: String): Double = transitions[prev]?.get(next) ?: 0.0
    fun feature(featureKey: String, key: String): Double = features[key]?.get(featureKey) ?: 0.0
    /** n(a): every launch counted for [key]. */
    fun launches(key: String): Double = feature(Features.N, key)
    fun featureTotal(featureKey: String): Double = featureTotals[featureKey] ?: 0.0
    fun totalLaunches(): Double = featureTotal(Features.N)

    companion object {
        const val DEFAULT_HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000
    }
}
