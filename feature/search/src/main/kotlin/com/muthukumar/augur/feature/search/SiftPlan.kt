package com.muthukumar.augur.feature.search

/**
 * What a thing is on the search page. Everything there is one object from the moment the page opens: only what it is,
 * and with that its place and size, changes.
 */
internal enum class Part(val size: Float) {
    /** An icon among all the others. */
    FIELD(FieldPlan.ICON),
    /** The best result, right above the text field; Return does it. */
    BEST(ResultPlan.BEST),
    /** Another app that matches, with its name under it. */
    BESIDE(ResultPlan.BESIDE),
    /** Anything else that was found, with its words next to it. */
    ROW(ResultPlan.ROW);

    /** Where a thing on a line of its own starts. */
    val edge get() = SIDE + if (this == ROW) (ResultPlan.BEST - ResultPlan.ROW) / 2 else 0f
}

/**
 * Where a thing's picture is, in dp. In the field [y] counts from the field's top; for a result it is above the bottom
 * of the page, and so negative.
 */
internal data class Spot(val part: Part, val x: Float, val y: Float) {
    val size get() = part.size
}

/** Between the edge of the screen and what stands on the page. */
internal const val SIDE = 18f

/** All apps as icons, side by side: [people] over them on a line of their own, then every app A–Z. */
internal class FieldPlan(private val apps: Int, private val people: Boolean, private val width: Float, height: Float) {
    /** With room for all of them nothing scrolls, and there is no need for the letters at the edge. */
    val fits = high(columns(SIDE)) <= height
    private val end = if (fits) SIDE else LETTERS
    val columns = columns(end)
    val high = high(columns)
    private val step = (width - SIDE - end - ICON) / (columns - 1)

    /** Six side by side, or fewer where they would touch. */
    private fun columns(end: Float) = ((width - SIDE - end + CLOSEST) / (ICON + CLOSEST)).toInt().coerceIn(2, MOST)
    private fun high(columns: Int) = ((if (people) 1 else 0) + (apps + columns - 1) / columns) * PITCH - GAP

    fun app(i: Int) = Spot(Part.FIELD, SIDE + i % columns * step, line(i) * PITCH)
    fun person(i: Int) = Spot(Part.FIELD, SIDE + i * step, 0f)
    /** The line app [i] is on, from the top. */
    fun line(i: Int): Int = i / columns + if (people) 1 else 0

    companion object {
        private const val MOST = 6
        private const val CLOSEST = 8f
        const val ICON = 44f
        const val GAP = 13f
        const val PITCH = ICON + GAP
        /** The letters at the edge, with their margin. */
        const val LETTERS = 34f
    }
}

/** The results from the bottom up, best first. Several other apps stand side by side, where the best of them was. */
internal class ResultPlan(results: List<SearchResult>, width: Float) {
    val spots: Map<String, Spot>
    val high: Float

    init {
        val out = LinkedHashMap<String, Spot>()
        val step = (width - 2 * SIDE - BESIDE) / (BESIDES - 1)
        val besides = results.drop(1).filterIsInstance<SearchResult.App>().takeIf { it.size > 1 }.orEmpty()
        var top = BOTTOM
        results.forEachIndexed { i, r ->
            when {
                i == 0 -> { out[r.key] = Spot(Part.BEST, Part.BEST.edge, -(top + BEST)); top += BEST + 18f }
                r !in besides -> { out[r.key] = Spot(Part.ROW, Part.ROW.edge, -(top + ROW)); top += ROW + 14f }
                r === besides.first() -> besides.chunked(BESIDES).forEach { line ->
                    top += NAME
                    line.forEachIndexed { n, app -> out[app.key] = Spot(Part.BESIDE, SIDE + n * step, -(top + BESIDE)) }
                    top += BESIDE + 16f
                }
            }
        }
        spots = out
        high = top
    }

    companion object {
        /** "The main result is way bigger. If its little bit smaller then it should be fine": 78 in the sketch. */
        const val BEST = 64f
        const val BESIDE = 52f
        const val ROW = 44f
        /** The name under an app. */
        const val NAME = 24f
        const val BESIDES = 4
        private const val BOTTOM = 14f
    }
}
