package com.muthukumar.augur.eval

/** A `Launch` row, as the live metrics need it. [key] is `pkg` or `pkg/shortcutId`. */
data class MLaunch(
    val id: Long,
    val ts: Long,
    val pkg: String,
    val source: String,
    val slot: Int?,
    val screenOnId: Long,
    val homeOriginated: Boolean,
)

/** A `ScreenOn` row. [arm] is the experiment arm it was stamped with ("A", "B" or null); [rowSize] the slots on the row's first page. */
data class MSession(val id: Long, val ts: Long, val unlockTs: Long?, val homeShownTs: Long?, val arm: String? = null, val rowSize: Int = ROW_SIZE) {
    companion object {
        /** The row's size before sessions were stamped with it. */
        const val ROW_SIZE = 4
    }
}

/** An `ACTIVITY_RESUMED` usage event: the moment an app actually came to the front. */
data class MResume(val sessionId: Long, val ts: Long, val pkg: String)

/** A correction (`Feedback` NOT_NOW or NEVER_HERE). */
data class MCorrection(val ts: Long)

class MetricsData(
    launches: List<MLaunch>,
    sessions: List<MSession>,
    resumes: List<MResume>,
    val corrections: List<MCorrection> = emptyList(),
) {
    val launches = launches.sortedWith(compareBy<MLaunch> { it.ts }.thenBy { it.id })
    val sessions = sessions.sortedWith(compareBy<MSession> { it.ts }.thenBy { it.id })
    val resumesBySession: Map<Long, List<MResume>> = resumes.sortedBy { it.ts }.groupBy { it.sessionId }
}

/**
 * The spec's live metrics over a time window (computed from the raw tables):
 * - [onRow]: of the apps you looked for (in the row, its second page, search or the A–Z list), how
 *   many were on the row's first page. The dock is left out: the row never offers a docked app;
 * - unlock-to-app ([unlockMedianMs], [unlockP75Ms]): `KEYGUARD_HIDDEN` → the target's
 *   `ACTIVITY_RESUMED` in the same session, for sessions whose first launch after unlock was
 *   home-originated;
 * - [searchShare]: home-originated launches from search or the A–Z list, over all of them;
 * - [correctionRate]: corrections per screen-on where home was shown.
 * A ratio is null when its denominator is 0.
 */
data class LiveStats(
    val homeLaunches: Int,
    /** From the row's first page, and from its second. */
    val rowLaunches: Int,
    val moreLaunches: Int,
    val searchLaunches: Int,
    val unlockN: Int,
    val unlockMedianMs: Long?,
    val unlockP75Ms: Long?,
    val homeSessions: Int,
    val corrections: Int,
    /** Step 5: returns to a task in progress through the ongoing pill, and launches from the clipboard chip. */
    val ongoingLaunches: Int = 0,
    val clipLaunches: Int = 0,
) {
    /** Launches you looked for on home. */
    val wanted: Int get() = rowLaunches + moreLaunches + searchLaunches
    val onRow: Double? get() = ratio(rowLaunches, wanted)
    val searchShare: Double? get() = ratio(searchLaunches, homeLaunches)
    val correctionRate: Double? get() = ratio(corrections, homeSessions)

    private fun ratio(a: Int, b: Int) = if (b == 0) null else a.toDouble() / b
}

object LiveMetrics {
    private val SEARCH_SOURCES = setOf("SEARCH", "APP_LIST")

    /**
     * Metrics for the screen sessions that started in `[start, end)` and pass [session] (an
     * experiment arm, which is stamped at the session's start). Launches and rows count through
     * their session, so a session that crosses a week boundary stays in the week it started in;
     * corrections count by their own time.
     */
    fun compute(d: MetricsData, start: Long, end: Long, session: (MSession) -> Boolean = { true }): LiveStats {
        val inWindow = d.sessions.filter { it.ts in start until end && session(it) }
        val ids = inWindow.mapTo(HashSet()) { it.id }

        val fromHome = d.launches.filter { it.homeOriginated && it.screenOnId in ids }
        val home = fromHome.filter { it.source != "ONGOING" }
        val rowSize = inWindow.associate { it.id to it.rowSize }
        val (row, more) = home.filter { it.source == "PREDICTION_ROW" }.partition { (it.slot ?: 1) <= rowSize.getValue(it.screenOnId) }
        val search = home.count { it.source in SEARCH_SOURCES }

        // Unlock-to-app: the session's first launch after unlock, if home started it.
        val bySession = d.launches.groupBy { it.screenOnId }
        val times = ArrayList<Long>()
        for (s in inWindow) {
            val unlock = s.unlockTs ?: continue
            val first = bySession[s.id]?.firstOrNull { it.ts >= unlock } ?: continue
            if (!first.homeOriginated) continue
            val resumed = d.resumesBySession[s.id]?.firstOrNull { it.pkg == first.pkg && it.ts >= first.ts } ?: continue
            times += resumed.ts - unlock
        }
        times.sort()

        val corrections = d.corrections.count { it.ts in start until end }
        return LiveStats(
            homeLaunches = home.size,
            rowLaunches = row.size,
            moreLaunches = more.size,
            searchLaunches = search,
            unlockN = times.size,
            unlockMedianMs = percentile(times, 0.5),
            unlockP75Ms = percentile(times, 0.75),
            homeSessions = inWindow.count { it.homeShownTs != null },
            corrections = corrections,
            ongoingLaunches = fromHome.count { it.source == "ONGOING" },
            clipLaunches = fromHome.count { it.source == "CLIP" },
        )
    }

    /** Nearest-rank percentile of sorted values; null when empty. */
    fun percentile(sorted: List<Long>, q: Double): Long? {
        if (sorted.isEmpty()) return null
        val rank = kotlin.math.ceil(q * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}
