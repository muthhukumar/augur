package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Rung
import com.muthukumar.augur.engine.Weights

data class RungDecision(val rung: Rung, val on: Boolean, val reason: String, val overridden: Boolean = false)

/** Which rungs are on, why, and the blend weights to use live. */
data class FlagDecision(val enabled: Set<Rung>, val rungs: List<RungDecision>, val weights: Weights)

/**
 * Spec: a rung is on only if the latest replay shows `top4(with) − top4(without) ≥ 2.0` points
 * with at least 300 held-out home-originated launches. L0 is always on. Rungs are tried in order
 * (L1, then L2), each against the rungs already on, so "without" is always the live baseline.
 * A manual override wins and its reason says what the replay would have decided.
 */
class FlagController(private val minLaunches: Int = MIN_LAUNCHES, private val minGainPoints: Double = MIN_GAIN_POINTS) {

    fun decide(n: Int, evaluate: (Set<Rung>) -> Metrics, overrides: Map<Rung, Boolean> = emptyMap()): Pair<Set<Rung>, List<RungDecision>> {
        val enabled = linkedSetOf(Rung.L0)
        val out = mutableListOf(RungDecision(Rung.L0, true, "Always on"))
        for (rung in LADDER) {
            val (auto, why) = if (n < minLaunches) {
                false to "Needs $minLaunches home launches in the held-out week; has $n"
            } else {
                val without = evaluate(enabled).top4
                val with = evaluate(enabled + rung).top4
                val gain = with - without
                (gain >= minGainPoints) to "Top-4 %.1f%% → %.1f%% (%+.1f points; needs +%.1f)".format(without, with, gain, minGainPoints)
            }
            val forced = overrides[rung]
            val on = forced ?: auto
            val reason = if (forced == null) why else "Manual override: ${if (forced) "on" else "off"}. Replay says ${if (auto) "on" else "off"}: $why"
            if (on) enabled += rung
            out += RungDecision(rung, on, reason, overridden = forced != null)
        }
        return enabled to out
    }

    companion object {
        const val MIN_LAUNCHES = 300
        const val MIN_GAIN_POINTS = 2.0
        /** The rungs FlagController decides in M3. L3 and L4 join in M5. */
        val LADDER = listOf(Rung.L1, Rung.L2)
    }
}

/** One `ReplayResult` row. */
data class ResultRow(val label: String, val scope: Scope, val metrics: Metrics, val window: Window)

data class ReplayReport(val window: Window, val rows: List<ResultRow>, val decision: FlagDecision)

/**
 * One full replay run: every configuration for both scopes, the flag decision (home-originated
 * launches only, per spec), and the weight grid search over the rungs that are on.
 */
class ReplayRun(private val harness: ReplayHarness, private val flags: FlagController = FlagController()) {

    fun run(data: ReplayData, window: Window, overrides: Map<Rung, Boolean> = emptyMap()): ReplayReport {
        val rows = ArrayList<ResultRow>()

        // HOME: the spec's evaluation, and the only scope that switches rungs.
        val home = harness.collect(data, window, Scope.HOME)
        val memo = LinkedHashMap<Set<Rung>, Metrics>()
        fun blend(rungs: Set<Rung>) = memo.getOrPut(rungs) { harness.evaluate(home, Config.Blend(rungs)) }
        FIXED.forEach { blend(it) }
        val (enabled, decisions) = flags.decide(home.size, ::blend, overrides)
        memo.forEach { (rungs, m) -> rows += ResultRow(Config.Blend(rungs).label, Scope.HOME, m, window) }
        rows += ResultRow(Config.Recent.label, Scope.HOME, harness.evaluate(home, Config.Recent), window)
        rows += ResultRow(Config.Frequent.label, Scope.HOME, harness.evaluate(home, Config.Frequent), window)
        var weights = Weights.DEFAULT
        if (enabled.size >= 2) {
            val (w, m) = harness.tune(home, enabled)
            weights = w
            rows += ResultRow(Config.Blend(enabled, w, tuned = true).label, Scope.HOME, m, window)
        }

        // ALL: every launch in the window, home-originated or not. Informational only.
        val all = harness.collect(data, window, Scope.ALL)
        for (c in FIXED.map { Config.Blend(it) } + Config.Recent + Config.Frequent) {
            rows += ResultRow(c.label, Scope.ALL, harness.evaluate(all, c), window)
        }
        val (w, m) = harness.tune(all, FIXED.last())
        rows += ResultRow(Config.Blend(FIXED.last(), w, tuned = true).label, Scope.ALL, m, window)

        return ReplayReport(window, rows, FlagDecision(enabled, decisions, weights))
    }

    companion object {
        /** The spec's configurations, before L3/L4 (M5): L0 alone, L0+L1, L0+L1+L2. */
        val FIXED = listOf(setOf(Rung.L0), setOf(Rung.L0, Rung.L1), setOf(Rung.L0, Rung.L1, Rung.L2))
    }
}
