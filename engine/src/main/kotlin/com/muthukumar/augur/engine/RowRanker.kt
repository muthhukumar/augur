package com.muthukumar.augur.engine

data class RowConfig(
    /**
     * A challenger takes a slot only if its p is more than this multiple of the app holding it. On
     * five weeks of real use 1.5 kept every hit that 1.15 did and changed 40% fewer slots.
     */
    val stickiness: Double = 1.5,
    val slots: Int = 4,
    /** An app keeps its slot only while it stays in this many top ranks. */
    val stickyTop: Int = 8,
)

/**
 * The corrections and guardrails that remove candidates. Keys are [Cand.key]s, except
 * [focusTagged], which holds packages: a tagged app's shortcuts are hidden with it.
 * - [focusTagged] only applies while [focusActive];
 * - [neverHere]: `NEVER_HERE` at the current place;
 * - [notNow]: `NOT_NOW` in this context bucket within the last 2 hours, or opened and left at once
 *   twice in a row ([Bounce.hidden]).
 */
data class Filters(
    val focusActive: Boolean = false,
    val focusTagged: Set<String> = emptySet(),
    val neverHere: Set<String> = emptySet(),
    val notNow: Set<String> = emptySet(),
) {
    fun removes(c: Cand) = (focusActive && c.pkg in focusTagged) || c.key in neverHere || c.key in notNow

    companion object {
        const val NOT_NOW_MS = 2 * 60 * 60 * 1000L
    }
}

/**
 * [slots]: what the row shows, null only when there aren't enough candidates. [more]: the next ranks,
 * for the row's second page.
 */
data class Row(val slots: List<Ranked?>, val more: List<Ranked>) {
    val keys: List<String?> get() = slots.map { it?.cand?.key }
}

/**
 * Builds the row ([RowConfig.slots]; 0–6 from the home layout) from a ranking. Run on screen-on and
 * on return home only, never while the row is being used. Every slot is filled.
 */
class RowRanker(private val config: RowConfig = RowConfig()) {

    /**
     * @param ranked the ranking, best first ([Ranker.rank]).
     * @param previous the keys the row showed last time, by slot (null = empty).
     * @param justUsed the package opened last in this screen session. If the row showed it, it stays:
     *   the ranking asks what comes *after* it, which says nothing about going back to it, and an app
     *   vanishing from the row because you just used it reads as the row losing it.
     */
    fun rank(ranked: List<Ranked>, filters: Filters, previous: List<String?> = emptyList(), justUsed: String? = null): Row {
        val eligible = ranked.filterNot { filters.removes(it.cand) }
        val byKey = eligible.associateBy { it.cand.key }
        val topKeys = eligible.take(config.stickyTop).map { it.cand.key }.toSet()
        val slots = arrayOfNulls<Ranked>(config.slots)
        val placed = HashSet<String>()

        // The app just left keeps its slot; an app still among the top ranks may.
        val reserved = HashMap<Int, Ranked>()
        previous.forEachIndexed { i, key ->
            if (i >= config.slots || key == null) return@forEachIndexed
            val r = byKey[key] ?: return@forEachIndexed
            if (justUsed != null && r.cand.pkg == justUsed) { slots[i] = r; placed += key } else if (key in topKeys) reserved[i] = r
        }

        // Every other slot goes to the best app left, unless the one holding it is about as good.
        for (i in slots.indices) {
            if (slots[i] != null) continue
            val held = reserved.values.mapTo(HashSet()) { it.cand.key }
            val challenger = eligible.firstOrNull { it.cand.key !in placed && it.cand.key !in held }
            val keeper = reserved.remove(i)
            val pick = when {
                keeper == null -> challenger
                challenger != null && challenger.p > config.stickiness * keeper.p -> challenger
                else -> keeper
            } ?: continue
            slots[i] = pick
            placed += pick.cand.key
        }

        // The second page: the best the row doesn't show.
        val more = eligible.filter { it.cand.key !in placed }.take(config.slots).mapIndexed { i, r -> r.copy(slot = config.slots + i + 1) }
        return Row(slots.mapIndexed { i, r -> r?.copy(slot = i + 1) }, more)
    }
}
