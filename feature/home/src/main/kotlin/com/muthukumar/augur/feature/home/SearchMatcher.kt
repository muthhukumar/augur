package com.muthukumar.augur.feature.home

import java.text.Normalizer

/** Spec: match order is label prefix > word-start > subsequence (fuzzy). */
enum class MatchKind { PREFIX, WORD_START, FUZZY }

/** [indices] are the matched character positions in the label, for bold highlighting. */
data class Match(val kind: MatchKind, val indices: List<Int>)

object SearchMatcher {
    fun match(label: String, query: String): Match? {
        val q = fold(query.trim())
        if (q.isEmpty()) return null
        // Folded one character at a time, remembering where each folded character came from, so a
        // label whose folding changes its length ("İ" → "i̇", a decomposed accent) still matches and
        // highlights the right characters.
        val (l, from) = foldMapped(label)

        fun origin(range: IntRange) = range.map { from[it] }.distinct()

        if (l.startsWith(q)) return Match(MatchKind.PREFIX, origin(q.indices))

        for (i in 1 until l.length) {
            if (from[i] != from[i - 1] && isWordStart(label, from[i]) && l.startsWith(q, i)) {
                return Match(MatchKind.WORD_START, origin(i until i + q.length))
            }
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
        items.mapNotNull { item -> match(label(item), query)?.let { item to it } }
            .sortedWith(
                compareBy<Pair<T, Match>> { it.second.kind.ordinal }
                    .thenByDescending { score(it.first) }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { label(it.first) },
            )

    /**
     * A built-in action: its name by prefix or word start (no fuzzy: an action shouldn't crowd app
     * results), or a [keywords] word by prefix from 2 letters ("torch" finds Flashlight; nothing
     * in the name is bold then).
     */
    fun matchAction(label: String, keywords: String, query: String): Match? {
        match(label, query)?.takeIf { it.kind != MatchKind.FUZZY }?.let { return it }
        val q = fold(query.trim())
        if (q.length < 2) return null
        return if (keywords.split(' ').any { fold(it).startsWith(q) }) Match(MatchKind.WORD_START, emptyList()) else null
    }

    /** A word starts after a space or punctuation, or at a lower→upper case change ("TeamChat"). */
    private fun isWordStart(s: String, i: Int): Boolean {
        val prev = s[i - 1]
        val c = s[i]
        return !prev.isLetterOrDigit() || (prev.isLowerCase() && c.isUpperCase())
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
}
