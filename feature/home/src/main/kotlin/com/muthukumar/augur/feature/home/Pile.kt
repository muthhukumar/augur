package com.muthukumar.augur.feature.home

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot

/** How a thing stands in the stack: folded to a row, open with its button, or as the scene that closes the day. */
internal enum class Look { ROW, OPEN, STAGE }

/** What a card shows. What is known about the thing changes in it; another thing or another look is another face. */
@Stable
internal class Face(now: Now, val look: Look) {
    var now by mutableStateOf(now)
    /** He wants more of it: when the task should come back, or what the word means. */
    var unfolded by mutableStateOf(false)
    /** It shows that more. */
    val wide: Boolean get() = when (val n = now) {
        is Now.Do -> unfolded && n.mark == null
        is Now.Word -> unfolded || n.told != null
        else -> false
    }
}

/**
 * A card of the stack. Coming, going, opening and folding up are all the same: its height goes to that of what it shows.
 * It stands on the edge below it, so it grows out of that edge and sinks back into it, and the cards next to it stay in
 * touch. What it shows is laid out once and only uncovered. Read [height] and [part] in layout or drawing.
 */
@Stable
internal class Card(now: Now, look: Look, still: Boolean) {
    var face by mutableStateOf(Face(now, look))
        private set
    /** What it showed until now, while it fades. */
    var before by mutableStateOf<Face?>(null)
        private set
    /** Whether it is meant to be there. */
    var here by mutableStateOf(true)
        private set
    /** Counts its moves. */
    var move by mutableIntStateOf(if (still) 0 else 1)
        private set
    /** He pushed it out: there is nothing left to see, only its room to close. */
    var pushed = false

    /** How high what it shows is. */
    var whole = 0
    private var way by mutableFloatStateOf(if (still) 1f else 0f)
    private var fromHeight = 0f
    private var fromPart = 0f

    val id: Any get() = face.now.id
    val height: Float get() = fromHeight + ((if (here) whole else 0) - fromHeight) * way
    /** How much of it is there, 0 to 1. */
    val part: Float get() = fromPart + ((if (here) 1f else 0f) - fromPart) * way
    /** How much of what it shows can be seen, and of what it showed [before]. */
    val shows: Float get() = if (before != null) smooth(.2f, .8f, way) else smooth(.1f, .75f, part)
    val showed: Float get() = 1f - smooth(0f, .4f, way)

    fun show(now: Now, look: Look, still: Boolean) {
        if (now.id != id || look != face.look) {
            start(still)
            before = face.takeUnless { still }
            face = Face(now, look)
        } else {
            face.now = now
            if (!here || still) start(still)
        }
        here = true
        pushed = false
    }

    fun leave() {
        if (!here) return
        start(still = false)
        here = false
    }

    private fun start(still: Boolean) {
        if (still) { if (way != 1f) { way = 1f; before = null }; return }
        val h = height
        val p = part
        fromHeight = h
        fromPart = p
        way = 0f
        move++
    }

    suspend fun run(spec: FiniteAnimationSpec<Float>) {
        if (way == 1f) return
        animate(0f, 1f, animationSpec = spec) { value, _ -> way = value }
        way = 1f
        before = null
    }
}

/**
 * The cards of the stack, from the top. One that is there keeps its place among the others for as long as he looks: what
 * is new comes in between, and a row opens where it is.
 */
@Stable
internal class Pile {
    val cards = mutableStateListOf<Card>()

    /** The height it comes to rest at, with [gap] between the cards. */
    fun rests(gap: Int): Int = cards.filter { it.here }.let { all -> all.sumOf { it.whole } + gap * (all.size - 1).coerceAtLeast(0) }

    /** Shows [things], the one with the id [open] open; [still] is at once, in just this order. */
    fun show(things: List<Now>, open: Any?, still: Boolean) = Snapshot.withoutReadObservation {
        fun look(n: Now) = if (n.id != open) Look.ROW else if (n is Now.Close && n.closing != null) Look.STAGE else Look.OPEN
        if (still) {
            val all = things.map { n -> cards.firstOrNull { it.id == n.id }?.apply { show(n, look(n), true) } ?: Card(n, look(n), true) }
            if (all != cards.toList()) { cards.clear(); cards.addAll(all) }
            return@withoutReadObservation
        }
        val gone = cards.filter { c -> c.here && things.none { it.id == c.id } }
        // What takes over from the open thing does so in its card: the place stays, only what it is about changes.
        val next = things.firstOrNull { n -> n.id == open && cards.none { it.id == n.id } }
        val turns = gone.firstOrNull { it.face.look != Look.ROW && !it.pushed }.takeIf { next != null }
        turns?.show(next!!, look(next), still = false)
        for (c in gone) if (c !== turns) c.leave()
        var last = -1
        for (n in things) {
            val at = cards.indexOfFirst { it.id == n.id }
            if (at >= 0) { cards[at].show(n, look(n), false); last = at }
            else { last++; cards.add(last, Card(n, look(n), false)) }
        }
    }

    /** The thing with the id [open] shows more than usual. */
    fun wide(open: Any?): Boolean = cards.any { it.here && it.id == open && it.face.wide }

    fun drop(card: Card) { cards.remove(card) }
}
