package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Engine
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.Rung
import com.muthukumar.augur.engine.Weights
import java.time.ZoneId

/** One `Launch` row, as replay needs it. */
data class RLaunch(
    val id: Long,
    val ts: Long,
    val pkg: String,
    val screenOnId: Long,
    val homeOriginated: Boolean,
    /** Set for a shortcut launched through Augur: counted under `pkg/shortcutId`, like live. */
    val shortcutId: String? = null,
)

/** The screen session's context (`ScreenOn` → `ContextSnapshot`) a launch happened in. */
data class RContext(val placeId: Long?, val motion: String, val headphones: Boolean, val charging: Boolean)

/**
 * The raw tables replay reads. Only raw rows: derived (and seeded) counts are never read, so
 * seeding is excluded by construction.
 */
class ReplayData(launches: List<RLaunch>, val contexts: Map<Long, RContext>) {
    val launches: List<RLaunch> = launches.sortedWith(compareBy<RLaunch> { it.ts }.thenBy { it.id })
}

data class Window(val start: Long, val end: Long) {
    operator fun contains(ts: Long) = ts in start..end

    companion object {
        /** The held-out window: the [holdoutMs] before [end]. */
        fun endingAt(end: Long, holdoutMs: Long) = Window(end - holdoutMs, end)
    }
}

/** Which launches are scored. The spec scores home-originated launches; ALL also scores the rest. */
enum class Scope { HOME, ALL }

/** A configuration under test. */
sealed interface Config {
    val label: String

    data class Blend(val rungs: Set<Rung>, val weights: Weights = Weights.DEFAULT, val tuned: Boolean = false) : Config {
        override val label: String get() {
            val ordered = Rung.entries.filter { it in rungs }
            val name = ordered.joinToString("+")
            return if (!tuned) name else "TUNED $name (" + ordered.joinToString("/") { "%.2f".format(weights[it]) } + ")"
        }
    }

    /** Reference: most recently launched first. */
    data object Recent : Config { override val label = "RECENT" }

    /** Reference: most launched first. */
    data object Frequent : Config { override val label = "FREQUENT" }
}

/** Top-1 and top-4 are percentages (points); MRR is 0–1. */
data class Metrics(val top1: Double, val top4: Double, val mrr: Double, val n: Int)

/**
 * One scored launch: every rung's log-probabilities over the candidates as they stood just
 * before it, plus what the two references need. The rungs' state never depends on the blend
 * weights, so one streaming pass serves every configuration and the whole weight grid.
 */
class EvalPoint(
    val launchId: Long,
    val ts: Long,
    val keys: List<String>,
    val target: Int,
    val logProbs: Map<Rung, DoubleArray>,
    val lastTs: LongArray,
    val launches: DoubleArray,
)

/**
 * The replay harness (spec: Evaluation tooling). Resets all derived state, streams launches in
 * time order and, at each scored launch in the held-out window, ranks the candidates with the
 * context as it was, records the launched candidate's rank, then applies the launch as an update.
 *
 * Leakage-free by construction: the ranking at a launch reads only counts built from earlier
 * launches, and the candidates are the apps launched before it plus the launched app itself.
 */
class ReplayHarness(private val zone: ZoneId, private val engineFactory: () -> Engine = { Engine() }) {

    fun collect(data: ReplayData, window: Window, scope: Scope, rungs: List<Rung> = SCORED_RUNGS): List<EvalPoint> {
        val engine = engineFactory()
        val seen = sortedSetOf<String>()
        val lastInSession = HashMap<Long, String>()
        val points = ArrayList<EvalPoint>()
        for (l in data.launches) {
            if (l.ts > window.end) break
            val c = data.contexts[l.screenOnId] ?: continue // a launch without a session context can't be replayed
            val ctx = Ctx(
                ts = l.ts,
                hourOfWeek = HourOfWeek.of(l.ts, zone),
                isWeekend = HourOfWeek.isWeekend(l.ts, zone),
                placeId = c.placeId,
                motion = c.motion,
                headphones = c.headphones,
                charging = c.charging,
                prevPkg = lastInSession[l.screenOnId],
            )
            val launched = Cand(l.pkg, l.shortcutId)
            if (l.ts in window && (scope == Scope.ALL || l.homeOriginated)) {
                val keys = (seen + launched.key).toList() // sorted
                val cands = keys.map { Cand(it) }
                points += EvalPoint(
                    launchId = l.id,
                    ts = l.ts,
                    keys = keys,
                    target = keys.indexOf(launched.key),
                    logProbs = rungs.associateWith { engine.logProbs(it, ctx, cands) },
                    lastTs = LongArray(keys.size) { engine.counts.lastTs(keys[it]) ?: Long.MIN_VALUE },
                    launches = DoubleArray(keys.size) { engine.counts.launches(keys[it]) },
                )
            }
            engine.onLaunch(ctx, launched)
            seen += launched.key
            lastInSession[l.screenOnId] = l.pkg
        }
        return points
    }

    /** The launched candidate's rank (1-based) under [config]; ties go to the smaller key, as in `Engine.rank`. */
    fun rank(p: EvalPoint, config: Config): Int {
        val score: (Int) -> Double = when (config) {
            is Config.Blend -> { i -> config.rungs.sumOf { r -> config.weights[r] * p.logProbs.getValue(r)[i] } }
            Config.Recent -> { i -> p.lastTs[i].toDouble() }
            Config.Frequent -> { i -> p.launches[i] }
        }
        val t = score(p.target)
        var rank = 1
        for (i in p.keys.indices) {
            if (i == p.target) continue
            val s = score(i)
            if (s > t || (s == t && i < p.target)) rank++ // keys are sorted, so a smaller index is a smaller key
        }
        return rank
    }

    fun evaluate(points: List<EvalPoint>, config: Config): Metrics {
        if (points.isEmpty()) return Metrics(0.0, 0.0, 0.0, 0)
        var top1 = 0
        var top4 = 0
        var rr = 0.0
        for (p in points) {
            val r = rank(p, config)
            if (r == 1) top1++
            if (r <= 4) top4++
            rr += 1.0 / r
        }
        val n = points.size
        return Metrics(100.0 * top1 / n, 100.0 * top4 / n, rr / n, n)
    }

    /**
     * Grid search over the blend weights of [rungs] (step 0.25, range 0–2), maximising top-4 on
     * the held-out window. Ties: higher MRR, then the first in grid order. A single rung has
     * nothing to tune (scaling it doesn't change the order), so it keeps its default weight.
     */
    fun tune(points: List<EvalPoint>, rungs: Set<Rung>): Pair<Weights, Metrics> {
        val ordered = Rung.entries.filter { it in rungs }
        val default = Config.Blend(rungs)
        if (ordered.size < 2 || points.isEmpty()) return Weights.DEFAULT to evaluate(points, default)
        val steps = (0..8).map { it * 0.25 }
        var best: Pair<Weights, Metrics>? = null
        fun visit(i: Int, acc: List<Double>) {
            if (i == ordered.size) {
                if (acc.all { it == 0.0 }) return
                val w = Weights(Weights.DEFAULT.w + ordered.zip(acc).toMap())
                val m = evaluate(points, Config.Blend(rungs, w))
                val b = best
                if (b == null || m.top4 > b.second.top4 || (m.top4 == b.second.top4 && m.mrr > b.second.mrr)) best = w to m
                return
            }
            for (s in steps) visit(i + 1, acc + s)
        }
        visit(0, emptyList())
        return best!!
    }

    companion object {
        /** The rungs replay scores in M3. L3 and L4 join in M5. */
        val SCORED_RUNGS = listOf(Rung.L0, Rung.L1, Rung.L2)
    }
}
