package com.muthukumar.augur.engine

import kotlin.math.exp
import kotlin.math.ln

/** Blend weights per rung. Defaults from the spec; the replay grid search tunes them. */
data class Weights(val w: Map<Rung, Double>) {
    operator fun get(r: Rung): Double = w[r] ?: 0.0

    companion object {
        val DEFAULT = Weights(mapOf(Rung.L0 to 1.0, Rung.L1 to 0.5, Rung.L2 to 1.0, Rung.L4 to 1.0))
    }
}

/**
 * The scorers over one shared [Counts], plus the blender. Live, the counts are loaded from the
 * database; in replay they are built by streaming launches through [onLaunch].
 */
class Engine(val counts: Counts = Counts(), beta: Double = 1.0, tauMs: Long = 30 * 60 * 1000L, alpha: Double = 1.0) {
    val scorers: Map<Rung, Scorer> = linkedMapOf(
        Rung.L0 to L0Scorer(counts, beta, tauMs),
        Rung.L1 to L1Scorer(counts, alpha),
        Rung.L2 to L2Scorer(counts),
    )

    fun logProbs(rung: Rung, ctx: Ctx, cands: List<Cand>): DoubleArray = scorers.getValue(rung).logProbs(ctx, cands)

    /**
     * Ranks [cands] by `score = Σ w_r · logProb_r` over the [enabled] rungs; `p` is the softmax of
     * the score. Ties go to the smaller key, so a ranking is deterministic. Reasons are worked out
     * for the first [explainTop] only.
     */
    fun rank(ctx: Ctx, cands: List<Cand>, enabled: Set<Rung>, weights: Weights = Weights.DEFAULT, explainTop: Int = 12): List<Ranked> {
        if (cands.isEmpty()) return emptyList()
        val rungs = scorers.keys.filter { it in enabled }
        val lps = rungs.map { logProbs(it, ctx, cands) }
        val score = DoubleArray(cands.size) { i -> rungs.indices.sumOf { r -> weights[rungs[r]] * lps[r][i] } }
        val p = softmax(score)
        val order = cands.indices.sortedWith(compareByDescending<Int> { score[it] }.thenBy { cands[it].key })
        val uniform = ln(1.0 / cands.size)
        return order.mapIndexed { pos, i ->
            val reason = if (pos >= explainTop) null else {
                // The rung with the largest blended contribution (lift over uniform) that has a reason.
                rungs.indices.sortedByDescending { r -> weights[rungs[r]] * (lps[r][i] - uniform) }
                    .firstNotNullOfOrNull { r -> scorers.getValue(rungs[r]).explain(ctx, cands[i]) }
            }
            Ranked(cands[i], p[i], reason)
        }
    }

    /** Applies one launch to the shared counts. [ctx] is the context it happened in. */
    fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand> = emptyList()) {
        counts.apply(launched.key, ctx.ts, ctx.toLaunchFeatures())
        scorers.values.forEach { it.onLaunch(ctx, launched, shown) }
    }
}

fun Ctx.toLaunchFeatures() = LaunchFeatures(hourOfWeek, isWeekend, placeId, motion, headphones, charging, prevPkg)

internal fun softmax(x: DoubleArray): DoubleArray {
    val lp = logSoftmax(x)
    return DoubleArray(lp.size) { exp(lp[it]) }
}
