package com.muthukumar.augur.feature.search

private const val DAY_MS = 86_400_000L
private const val CALM_MS = 14 * DAY_MS
private const val FULL_MS = 60 * DAY_MS

/** 0 up to 14 days without an open, then rising evenly to 1 at 60 days. */
internal fun dust(lastTs: Long, now: Long): Float {
    val since = now - lastTs
    if (since <= CALM_MS) return 0f
    if (since >= FULL_MS) return 1f
    return (since - CALM_MS).toFloat() / (FULL_MS - CALM_MS)
}
