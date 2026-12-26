package com.muthukumar.augur.feature.search

import java.text.Normalizer

/**
 * How a label matches, best first: from its start, from the start of a word, with its first letter and the others in
 * order somewhere after it (fuzzy), or with all of them in order somewhere (scattered).
 */
enum class MatchKind {
    PREFIX, WORD_START, FUZZY, SCATTERED;

    /** The letters stand together, as he typed them. */
    val close get() = this < FUZZY
}

object SearchMatcher {
    // Compiled once: folding used to build a Regex for every character of every label on every
    // keystroke, which made typing in search lag.
    private val MARKS = Regex("\\p{M}+")
    /** Words he can't see: after a letter or two they would only come and go again. */
    private const val MIN_KEYWORD = 3

    /**
     * A label folded once: its folded text and where its words start. Match against this instead of
     * refolding every label for every query.
     */
    class Prepared internal constructor(
        val label: String,
        internal val folded: String,
        internal val wordStarts: IntArray,
    )

    /** Folds [label] once; reuse the result for every query. */
    fun prepare(label: String): Prepared {
        val (folded, from) = foldMapped(label)
        return prepared(label, folded, label, from)
    }

    /** [folded] was folded from [source]; [from] says which character of it each one came from. */
    private fun prepared(label: String, folded: String, source: String, from: IntArray): Prepared {
        val starts = ArrayList<Int>()
        for (i in 1 until folded.length) {
            if (from[i] != from[i - 1] && isWordStart(source, from[i])) starts += i
        }
        return Prepared(label, folded, starts.toIntArray())
    }

    /** The trimmed query, folded for matching. Empty when the query is blank. */
    fun foldQuery(query: String): String = fold(query.trim())

    fun match(label: String, query: String): MatchKind? {
        val q = foldQuery(query)
        if (q.isEmpty()) return null
        return matchPrepared(prepare(label), q)
    }

    /** Matches [prepared] against an already folded query ([foldQuery]). */
    fun matchPrepared(prepared: Prepared, foldedQuery: String): MatchKind? {
        val q = foldedQuery
        if (q.isEmpty()) return null
        val l = prepared.folded
        if (l.startsWith(q)) return MatchKind.PREFIX
        for (i in prepared.wordStarts) if (l.startsWith(q, i)) return MatchKind.WORD_START

        var j = 0
        for (c in l) if (j < q.length && c == q[j]) j++
        return if (j < q.length) null else if (l[0] == q[0]) MatchKind.FUZZY else MatchKind.SCATTERED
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
    fun <T> rank(items: List<T>, query: String, label: (T) -> String, score: (T) -> Double = { 0.0 }): List<Pair<T, MatchKind>> =
        rankPrepared(prepareAll(items, label), query, score)

    /** [rank]'s inputs with labels folded once by [prepare], for repeated queries. */
    fun <T> prepareAll(items: List<T>, label: (T) -> String): List<Pair<T, Prepared>> =
        items.map { it to prepare(label(it)) }

    fun <T> rankPrepared(items: List<Pair<T, Prepared>>, query: String, score: (T) -> Double = { 0.0 }): List<Pair<T, MatchKind>> =
        rankPreparedFolded(items, foldQuery(query), score)

    internal fun <T> rankPreparedFolded(
        items: List<Pair<T, Prepared>>,
        foldedQuery: String,
        score: (T) -> Double = { 0.0 },
    ): List<Pair<T, MatchKind>> {
        if (foldedQuery.isEmpty()) return emptyList()
        val hits = ArrayList<Triple<T, Prepared, MatchKind>>()
        for ((item, prepared) in items) {
            matchPrepared(prepared, foldedQuery)?.let { hits += Triple(item, prepared, it) }
        }
        hits.sortWith(
            compareBy<Triple<T, Prepared, MatchKind>> { it.third.ordinal }
                .thenByDescending { score(it.first) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.second.label },
        )
        return hits.map { it.first to it.third }
    }

    /** A built-in action's name and keywords, folded once for repeated queries. */
    class PreparedAction internal constructor(
        val label: String,
        internal val labelPrepared: Prepared,
        /** [label] without punctuation, when it has any ("Wi-Fi" matches "wifi"). */
        internal val plainPrepared: Prepared?,
        internal val keywords: List<String>,
    )

    fun prepareAction(label: String, keywords: String): PreparedAction =
        PreparedAction(label, prepare(label), preparePlain(label), keywords.split(' ').map { fold(it) })

    /** [label] with punctuation dropped; null when it has none. */
    private fun preparePlain(label: String): Prepared? {
        val plain = label.filter(Char::isLetterOrDigit)
        if (plain.length == label.length) return null
        val (folded, from) = foldMapped(plain)
        return prepared(label, folded, plain, from)
    }

    /**
     * A built-in action: its name, or its name without punctuation ("wifi" for Wi-Fi), by prefix
     * or word start; or a [PreparedAction.keywords] word by prefix from 3 letters ("torch" finds
     * Flashlight). No fuzzy: an action shouldn't crowd app results.
     */
    fun matchAction(prepared: PreparedAction, foldedQuery: String): MatchKind? {
        val q = foldedQuery
        if (q.isEmpty()) return null
        matchPrepared(prepared.labelPrepared, q)?.takeIf { it.close }?.let { return it }
        prepared.plainPrepared?.let { plain ->
            matchPrepared(plain, q)?.takeIf { it.close }?.let { return it }
        }
        if (q.length < MIN_KEYWORD) return null
        return if (prepared.keywords.any { it.startsWith(q) }) MatchKind.WORD_START else null
    }

    fun matchAction(label: String, keywords: String, query: String): MatchKind? {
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
