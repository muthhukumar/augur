package com.muthukumar.augur.engine

import kotlin.math.exp
import kotlin.math.ln

/**
 * How much of a blended probability is plain habit (L0: how often and how lately you use it). The
 * scorers multiply, so one that is sure something is wrong *here* could push a daily favourite out of
 * sight. With this share left to habit it slides down instead of vanishing.
 */
const val HABIT_SHARE = 0.25

/** Blend weights per scorer. */
data class Weights(val w: Map<Rung, Double>) {
    operator fun get(r: Rung): Double = w[r] ?: 0.0

    companion object {
        val DEFAULT = Weights(mapOf(Rung.L0 to 1.0, Rung.L1 to 0.5, Rung.L2 to 1.0))
    }
}

/**
 * Ranks things with only a handful of uses each (quick actions, widgets) from [Counts]. Apps have
 * enough launches to learn from, so the row uses [Ranker] instead.
 */
class Engine(
    val counts: Counts = Counts(),
    beta: Double = 1.0,
    tauMs: Long = 30 * 60 * 1000L,
    alpha: Double = 1.0,
) {
    val scorers: Map<Rung, Scorer> = linkedMapOf(
        Rung.L0 to L0Scorer(counts, beta, tauMs),
        Rung.L1 to L1Scorer(counts, alpha),
        Rung.L2 to L2Scorer(counts),
    )

    fun logProbs(rung: Rung, ctx: Ctx, cands: List<Cand>): DoubleArray = scorers.getValue(rung).logProbs(ctx, cands)

    /**
     * Ranks [cands] over the [enabled] scorers: `score = Σ w_r · logProb_r`, then
     * `p = (1 − [HABIT_SHARE]) · softmax(score) + [HABIT_SHARE] · p_L0` (plain softmax without L0).
     * Ties go to the smaller key, so a ranking is deterministic. Reasons are worked out for the first
     * [explainTop] only.
     */
    fun rank(ctx: Ctx, cands: List<Cand>, enabled: Set<Rung>, weights: Weights = Weights.DEFAULT, explainTop: Int = 12): List<Ranked> {
        if (cands.isEmpty()) return emptyList()
        val rungs = scorers.keys.filter { it in enabled }
        val lps = rungs.map { logProbs(it, ctx, cands) }
        val blend = softmax(DoubleArray(cands.size) { i -> rungs.indices.sumOf { r -> weights[rungs[r]] * lps[r][i] } })
        val habit = lps.getOrNull(rungs.indexOf(Rung.L0))
        val p = if (habit == null) blend else DoubleArray(cands.size) { (1 - HABIT_SHARE) * blend[it] + HABIT_SHARE * exp(habit[it]) }
        val order = cands.indices.sortedWith(compareByDescending<Int> { p[it] }.thenBy { cands[it].key })
        val uniform = ln(1.0 / cands.size)
        return order.mapIndexed { pos, i ->
            val reason = if (pos >= explainTop) null else {
                // The scorer with the largest blended contribution (lift over uniform) that has a reason.
                rungs.indices.sortedByDescending { r -> weights[rungs[r]] * (lps[r][i] - uniform) }
                    .firstNotNullOfOrNull { r -> scorers.getValue(rungs[r]).explain(ctx, cands[i]) }
            }
            Ranked(cands[i], p[i], reason)
        }
    }

    /** Counts one use. [ctx] is the context it happened in. */
    fun onLaunch(ctx: Ctx, launched: Cand) = counts.apply(launched.key, ctx.ts, ctx.toLaunchFeatures())
}

fun Ctx.toLaunchFeatures() = LaunchFeatures(hourOfWeek, isWeekend, placeId, motion, headphones, charging, prevPkg)

internal fun softmax(x: DoubleArray): DoubleArray {
    val lp = logSoftmax(x)
    return DoubleArray(lp.size) { exp(lp[it]) }
}
