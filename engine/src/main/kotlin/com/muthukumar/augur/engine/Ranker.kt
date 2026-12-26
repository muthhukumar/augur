package com.muthukumar.augur.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Who ranked the row. */
enum class RankedBy { HABIT, LEARNED }

/** The learned ranker: one weight per [Signal]. An app's score is the weighted sum of its signals. */
class RankerModel(val weights: DoubleArray) {
    init { require(weights.size == Signal.entries.size) }

    fun score(x: DoubleArray): Double {
        var s = 0.0
        for (j in weights.indices) s += weights[j] * x[j]
        return s
    }

    /**
     * How much of the push towards the app you opened came from each kind of clue, over [choices]; the
     * shares add up to 1. A clue that pointed the other way more often than not counts as 0.
     */
    fun credit(choices: List<Choice>): Map<Clue, Double> {
        val push = DoubleArray(Clue.entries.size)
        for (c in choices) for (s in Signal.entries) {
            val usual = c.x.sumOf { it[s.ordinal] } / c.x.size
            push[s.clue.ordinal] += weights[s.ordinal] * (c.x[c.target][s.ordinal] - usual)
        }
        val total = push.sumOf { it.coerceAtLeast(0.0) }
        return Clue.entries.associateWith { if (total > 0) push[it.ordinal].coerceAtLeast(0.0) / total else 0.0 }
    }

    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(FORMAT)
            out.writeInt(weights.size)
            for (s in Signal.entries) { out.writeUTF(s.name); out.writeDouble(weights[s.ordinal]) }
        }
        return bytes.toByteArray()
    }

    companion object {
        /** 1 was the one-weight-per-app-and-context model this one replaced. */
        private const val FORMAT = 2

        /** What ships: [Signal.weight]. */
        val SHIPPED = RankerModel(DoubleArray(Signal.entries.size) { Signal.entries[it].weight })

        /** Null for a model of another format or with other signals: it can't be used, train again. */
        fun decode(bytes: ByteArray): RankerModel? = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            if (input.readInt() != FORMAT || input.readInt() != Signal.entries.size) return null
            val w = DoubleArray(Signal.entries.size)
            for (s in Signal.entries) { if (input.readUTF() != s.name) return null; w[s.ordinal] = input.readDouble() }
            RankerModel(w)
        }
    }
}

/** Ranks the row's candidates for a moment, from [log]. */
class Ranker(val log: UsageLog) {

    /**
     * [cands] best first, with `p` summing to 1 over them; ties go to the smaller key, so a ranking
     * is deterministic. [model] null ranks by habit alone. The first [explainTop] carry a reason: what
     * is special about now if anything is, else that you use the app a lot.
     */
    fun rank(ctx: Ctx, cands: List<Cand>, model: RankerModel?, explainTop: Int = 12): List<Ranked> {
        if (cands.isEmpty()) return emptyList()
        val m = Moment(log, ctx.ts, ctx.placeId, ctx.prevPkg)
        val x = Array(cands.size) { i -> DoubleArray(Signal.entries.size).also { m.signals(cands[i].key, it) } }
        val p = softmax(DoubleArray(cands.size) { i -> model?.score(x[i]) ?: m.habitScore(cands[i].key) })
        val order = cands.indices.sortedWith(compareByDescending<Int> { p[it] }.thenBy { cands[it].key })
        val mean = DoubleArray(Signal.entries.size) { j -> x.sumOf { it[j] } / x.size }
        val why = model ?: RankerModel.SHIPPED
        return order.mapIndexed { pos, i ->
            Ranked(cands[i], p[i], if (pos < explainTop) explain(m, cands[i].key, x[i], mean, why) else null)
        }
    }

    private fun explain(m: Moment, key: String, x: DoubleArray, mean: DoubleArray, model: RankerModel): Reason? {
        fun lift(s: Signal, usual: Double) = s to model.weights[s.ordinal] * (x[s.ordinal] - usual)
        val (much, special) = Signal.entries.partition { it == Signal.HABIT || it == Signal.LATELY }
        // Every app near the top is one you use a lot, so that says nothing while something else does.
        // The other signals are 0 for "as usual": less than that in other apps is no reason for this one.
        val why = special.map { lift(it, mean[it.ordinal].coerceAtLeast(0.0)) }.filter { it.second >= WORTH_SAYING }.sortedByDescending { it.second } +
            much.map { lift(it, mean[it.ordinal]) }.filter { it.second > 0 }.sortedByDescending { it.second }
        return why.firstNotNullOfOrNull { m.reason(it.first, key) }
    }

    private companion object {
        /** A signal is a reason when it makes the app at least a fifth more likely than the others. */
        val WORTH_SAYING = ln(1.2)
    }
}

/** One launch the ranker learns from: the signals of every app it could have been, and which one it was. */
class Choice(val x: Array<DoubleArray>, val target: Int)

/**
 * Fits the weights to what you actually opened: the weights that make your real choices the most
 * likely ones (a conditional logit), held near [RankerModel.SHIPPED] until there is enough evidence
 * to move away from it. Newton's method on a convex problem: same launches, same weights.
 */
object RankerTrainer {
    /** How many launches' worth of evidence the shipped weights stand for. */
    const val PRIOR = 30.0
    private const val MAX_STEPS = 25

    fun train(choices: List<Choice>, prior: RankerModel = RankerModel.SHIPPED): RankerModel {
        if (choices.isEmpty()) return prior
        val d = Signal.entries.size
        val ridge = spread(choices).let { sd -> DoubleArray(d) { PRIOR * (sd[it] * sd[it] + 1e-6) } }
        var w = prior.weights.copyOf()
        var f = loss(choices, w, prior.weights, ridge)
        repeat(MAX_STEPS) {
            val g = DoubleArray(d) { ridge[it] * (w[it] - prior.weights[it]) }
            val h = Array(d) { i -> DoubleArray(d) { j -> if (i == j) ridge[i] else 0.0 } }
            for (c in choices) addDerivatives(c, w, g, h)
            val step = solve(h, g)
            var t = 1.0
            while (t > 1e-6) {
                val next = DoubleArray(d) { w[it] - t * step[it] }
                val fNext = loss(choices, next, prior.weights, ridge)
                if (fNext <= f) {
                    val done = f - fNext < 1e-9 * f
                    w = next
                    f = fNext
                    if (done) return RankerModel(w)
                    break
                }
                t /= 2
            }
            if (t <= 1e-6) return RankerModel(w)
        }
        return RankerModel(w)
    }

    private fun loss(choices: List<Choice>, w: DoubleArray, prior: DoubleArray, ridge: DoubleArray): Double {
        var f = w.indices.sumOf { ridge[it] * (w[it] - prior[it]) * (w[it] - prior[it]) / 2 }
        for (c in choices) {
            val s = DoubleArray(c.x.size) { dot(w, c.x[it]) }
            val max = s.max()
            f += ln(s.sumOf { exp(it - max) }) - (s[c.target] - max)
        }
        return f
    }

    private fun addDerivatives(c: Choice, w: DoubleArray, g: DoubleArray, h: Array<DoubleArray>) {
        val p = softmax(DoubleArray(c.x.size) { dot(w, c.x[it]) })
        val mean = DoubleArray(w.size) { j -> c.x.indices.sumOf { p[it] * c.x[it][j] } }
        for (j in w.indices) g[j] += mean[j] - c.x[c.target][j]
        for (r in c.x.indices) {
            val x = c.x[r]
            for (i in w.indices) {
                val a = p[r] * (x[i] - mean[i])
                for (j in 0..i) h[i][j] += a * (x[j] - mean[j])
            }
        }
    }

    private fun spread(choices: List<Choice>): DoubleArray {
        val rows = choices.sumOf { it.x.size }.toDouble()
        return DoubleArray(Signal.entries.size) { j ->
            val mean = choices.sumOf { c -> c.x.sumOf { it[j] } } / rows
            sqrt(choices.sumOf { c -> c.x.sumOf { (it[j] - mean) * (it[j] - mean) } } / rows)
        }
    }

    /** `h · x = g` for a symmetric positive definite [h] (its lower triangle), by Cholesky. */
    private fun solve(h: Array<DoubleArray>, g: DoubleArray): DoubleArray {
        val n = g.size
        val l = Array(n) { DoubleArray(n) }
        for (i in 0 until n) for (j in 0..i) {
            var s = h[i][j]
            for (k in 0 until j) s -= l[i][k] * l[j][k]
            l[i][j] = if (i == j) sqrt(s) else s / l[j][j]
        }
        val y = DoubleArray(n)
        for (i in 0 until n) { var s = g[i]; for (k in 0 until i) s -= l[i][k] * y[k]; y[i] = s / l[i][i] }
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) { var s = y[i]; for (k in i + 1 until n) s -= l[k][i] * x[k]; x[i] = s / l[i][i] }
        return x
    }

    private fun dot(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}
