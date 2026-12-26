package com.muthukumar.augur.engine

/** Learns from when the phone was locked and unlocked how long he leaves it alone before he comes back to something new. */
object Breaks {
    /** Until his log says better. */
    const val USUAL_MS = 10L * 60 * 1000
    private const val AT_LEAST = 50

    /** Longer than four out of five of his [breaks]; null while there are too few to tell. */
    fun long(breaks: List<Long>): Long? = if (breaks.size < AT_LEAST) null else breaks.sorted()[breaks.size * 4 / 5]
}

/** One break: from the screen going off to the unlock. A notification that lights the screen up doesn't end it. */
class Break {
    private var since: Long? = null

    fun screenOff(now: Long) { if (since == null) since = now }

    /** How long it has been until [now]. A phone that comes on without being [locked] is in use again. */
    fun screenOn(now: Long, locked: Boolean): Long = (since?.let { now - it } ?: 0L).also { if (!locked) since = null }

    /** How long it was. */
    fun unlocked(now: Long): Long = screenOn(now, locked = false)
}
