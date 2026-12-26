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

/** The feature keys [Counts] stores. */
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

/** The counts behind [Engine]'s scorers, built by feeding uses through [apply] in time order. */
class Counts(val halfLifeMs: Long = DEFAULT_HALF_LIFE_MS) {
    class App(var decayed: Double, var lastTs: Long)

    internal val apps = HashMap<String, App>()
    internal val transitions = HashMap<String, HashMap<String, Double>>()
    internal val features = HashMap<String, HashMap<String, Double>>()
    /** Σ over keys of each feature's count: L2's `p(f)` for explanations. */
    private val featureTotals = HashMap<String, Double>()
    /** Distinct place values seen, for L2's `|V_place|`. */
    internal val placeKeys = HashSet<String>()

    /**
     * One event of [weight] (a launch is 1.0). Widget feedback uses fractional and negative weights
     * (spec: tap 1.0, pin 2.0, dwell 0.3, swipe-away −0.5); a count never goes below 0.
     */
    fun apply(key: String, ts: Long, f: LaunchFeatures, weight: Double = 1.0) {
        val old = apps[key]
        if (old == null) {
            apps[key] = App(weight.coerceAtLeast(0.0), ts)
        } else {
            old.decayed = (old.decayed * 2.0.pow(-(ts - old.lastTs).toDouble() / halfLifeMs) + weight).coerceAtLeast(0.0)
            old.lastTs = ts
        }
        addTransition(f.prevPkg ?: Features.UNLOCK, key, weight)
        for ((k, d) in Features.forLaunch(f)) addFeature(k, key, d * weight)
    }

    private fun addTransition(prev: String, next: String, delta: Double) {
        val m = transitions.getOrPut(prev) { HashMap() }
        m[next] = ((m[next] ?: 0.0) + delta).coerceAtLeast(0.0)
    }

    private fun addFeature(featureKey: String, key: String, delta: Double) {
        val m = features.getOrPut(key) { HashMap() }
        val old = m[featureKey] ?: 0.0
        val new = (old + delta).coerceAtLeast(0.0)
        m[featureKey] = new
        featureTotals[featureKey] = (featureTotals[featureKey] ?: 0.0) + (new - old)
        if (featureKey.startsWith(Family.PLACE.prefix)) placeKeys += featureKey
    }

    /** `c_now`: the decayed count brought forward to [now]. */
    fun decayedAt(key: String, now: Long): Double =
        apps[key]?.let { it.decayed * 2.0.pow(-(now - it.lastTs).coerceAtLeast(0).toDouble() / halfLifeMs) } ?: 0.0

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
