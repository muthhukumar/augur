package com.muthukumar.augur.feature.home

import java.text.Normalizer

/** Spec: match order is label prefix > word-start > subsequence (fuzzy). */
enum class MatchKind { PREFIX, WORD_START, FUZZY }

/** [indices] are the matched character positions in the label, for bold highlighting. */
data class Match(val kind: MatchKind, val indices: List<Int>)

object SearchMatcher {
    // Compiled once: folding used to build a Regex for every character of every label on every
    // keystroke, which made typing in search lag.
    private val MARKS = Regex("\\p{M}+")

    /**
     * A label folded once: its folded text, where each folded character came from in the label
     * (for highlighting), and where its word starts are. Match against this instead of refolding
     * every label for every query.
     */
    class Prepared internal constructor(
        val label: String,
        internal val folded: String,
        internal val from: IntArray,
        internal val wordStarts: IntArray,
    )

    /** Folds [label] once; reuse the result for every query. */
    fun prepare(label: String): Prepared {
        val (folded, from) = foldMapped(label)
        val starts = ArrayList<Int>()
        for (i in 1 until folded.length) {
            if (from[i] != from[i - 1] && isWordStart(label, from[i])) starts += i
        }
        return Prepared(label, folded, from, starts.toIntArray())
    }

    /** The trimmed query, folded for matching. Empty when the query is blank. */
    fun foldQuery(query: String): String = fold(query.trim())

    fun match(label: String, query: String): Match? {
        val q = foldQuery(query)
        if (q.isEmpty()) return null
        return matchPrepared(prepare(label), q)
    }

    /** Matches [prepared] against an already folded query ([foldQuery]). */
    fun matchPrepared(prepared: Prepared, foldedQuery: String): Match? {
        val q = foldedQuery
        if (q.isEmpty()) return null
        val l = prepared.folded
        val from = prepared.from

        fun origin(range: IntRange) = range.map { from[it] }.distinct()

        if (l.startsWith(q)) return Match(MatchKind.PREFIX, origin(q.indices))

        for (i in prepared.wordStarts) {
            if (l.startsWith(q, i)) return Match(MatchKind.WORD_START, origin(i until i + q.length))
        }

        val idx = ArrayList<Int>(q.length)
        var j = 0
        for (i in l.indices) {
            if (j < q.length && l[i] == q[j]) {
                idx += i
                j++
            }
        }
        return if (j == q.length) Match(MatchKind.FUZZY, idx.map { from[it] }.distinct()) else null
    }

    /** [label] folded, and for each folded character the index of the label character it came from. */
    private fun foldMapped(label: String): Pair<String, IntArray> {
        val out = StringBuilder(label.length)
        val from = ArrayList<Int>(label.length)
        var i = 0
        while (i < label.length) {
            val n = Character.charCount(label.codePointAt(i))
            val f = fold(label.substring(i, i + n))
            out.append(f)
            repeat(f.length) { from += i }
            i += n
        }
        return out.toString() to from.toIntArray()
    }

    /**
     * Ranks [items] for [query]: match kind first, then [score] (blended p; equal for all in M2),
     * then label A–Z. Items that don't match are dropped.
     */
    fun <T> rank(items: List<T>, query: String, label: (T) -> String, score: (T) -> Double = { 0.0 }): List<Pair<T, Match>> =
        rankPrepared(prepareAll(items, label), query, score)

    /** [rank]'s inputs with labels folded once by [prepare], for repeated queries. */
    fun <T> prepareAll(items: List<T>, label: (T) -> String): List<Pair<T, Prepared>> =
        items.map { it to prepare(label(it)) }

    fun <T> rankPrepared(items: List<Pair<T, Prepared>>, query: String, score: (T) -> Double = { 0.0 }): List<Pair<T, Match>> =
        rankPreparedFolded(items, foldQuery(query), score)

    internal fun <T> rankPreparedFolded(
        items: List<Pair<T, Prepared>>,
        foldedQuery: String,
        score: (T) -> Double = { 0.0 },
    ): List<Pair<T, Match>> {
        if (foldedQuery.isEmpty()) return emptyList()
        val hits = ArrayList<Triple<T, Prepared, Match>>()
        for ((item, prepared) in items) {
            matchPrepared(prepared, foldedQuery)?.let { hits += Triple(item, prepared, it) }
        }
        hits.sortWith(
            compareBy<Triple<T, Prepared, Match>> { it.third.kind.ordinal }
                .thenByDescending { score(it.first) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.label },
        )
        return hits.map { it.first to it.third }
    }

    /** A built-in action's name and keywords, folded once for repeated queries. */
    class PreparedAction internal constructor(
        val label: String,
        internal val labelPrepared: Prepared,
        internal val keywords: List<String>,
    )

    fun prepareAction(label: String, keywords: String): PreparedAction =
        PreparedAction(label, prepare(label), keywords.split(' ').map { fold(it) })

    /**
     * A built-in action: its name by prefix or word start (no fuzzy: an action shouldn't crowd app
     * results), or a [PreparedAction.keywords] word by prefix from 2 letters ("torch" finds
     * Flashlight; nothing in the name is bold then).
     */
    fun matchAction(prepared: PreparedAction, foldedQuery: String): Match? {
        val q = foldedQuery
        if (q.isEmpty()) return null
        matchPrepared(prepared.labelPrepared, q)?.takeIf { it.kind != MatchKind.FUZZY }?.let { return it }
        if (q.length < 2) return null
        return if (prepared.keywords.any { it.startsWith(q) }) Match(MatchKind.WORD_START, emptyList()) else null
    }

    fun matchAction(label: String, keywords: String, query: String): Match? {
        val q = foldQuery(query)
        if (q.isEmpty()) return null
        return matchAction(prepareAction(label, keywords), q)
    }

    /** A word starts after a space or punctuation, or at a lower→upper case change ("TeamChat"). */
    private fun isWordStart(s: String, i: Int): Boolean {
        val prev = s[i - 1]
        val c = s[i]
        return !prev.isLetterOrDigit() || (prev.isLowerCase() && c.isUpperCase())
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
}
