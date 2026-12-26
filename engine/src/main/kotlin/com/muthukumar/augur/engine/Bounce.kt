package com.muthukumar.augur.engine

/**
 */
object Bounce {
    const val BOUNCE_MS = 3_000L
    const val REPEAT_MS = 30 * 60 * 1000L

    /** The keys to leave out at [now]: bounced at least twice in the last [REPEAT_MS]. [bounces] are (key, ts). */
    fun hidden(bounces: List<Pair<String, Long>>, now: Long): Set<String> =
        bounces.filter { now - it.second in 0..REPEAT_MS }.groupingBy { it.first }.eachCount().filterValues { it >= 2 }.keys

    fun isBounce(launchTs: Long, backTs: Long): Boolean = backTs - launchTs in 0..BOUNCE_MS
}
