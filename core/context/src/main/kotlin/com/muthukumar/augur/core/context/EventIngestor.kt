package com.muthukumar.augur.core.context

import androidx.room.withTransaction
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.CountUpdater
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.ScreenOn
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType
import com.muthukumar.augur.core.data.settings.AugurSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** One event as `UsageStatsManager.queryEvents` returns it. */
data class RawUsageEvent(val ts: Long, val pkg: String, val cls: String?, val type: Int)

/** `UsageStatsManager.queryEvents(from, to)`, behind an interface so tests can feed synthetic logs. */
fun interface UsageEventSource {
    fun query(fromTs: Long, toTs: Long): List<RawUsageEvent>
}

/** Packages whose foreground time is not a launch: Augur itself and the current home app. */
fun interface ExcludedPackages {
    fun get(): Set<String>
}

/** Live context signals the ingestor copies onto screen sessions it reconstructs. */
fun interface LiveSampler {
    /** Takes a live sample, stores it as a `ContextSnapshot` and returns it. */
    suspend fun sampleAndStore(): ContextSnapshot
}

data class IngestResult(val inserted: Int, val launches: Int, val gap: Boolean, val cursor: Long)

/**
 * Copies new usage events into the encrypted log (spec: Data collection → Event ingestion).
 *
 * Idempotent: events at or before the newest stored event are dropped inside the insert
 * transaction, so a repeated run, or a DataStore cursor that lags a committed insert, inserts
 * nothing twice. Launches and their L0–L2 count updates are written in the same transaction.
 *
 * Launches (M1, before Augur is the home app): an `ACTIVITY_RESUMED` of a package other than the
 * excluded ones, when the previously resumed package in the session was a different one. All are
 * `source = OTHER`, `homeOriginated = false`.
 */
@Singleton
class EventIngestor @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val source: UsageEventSource,
    private val excludedPackages: ExcludedPackages,
    private val sampler: LiveSampler,
    private val counts: CountUpdater,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val mutex = Mutex()

    suspend fun ingest(): IngestResult = mutex.withLock {
        val now = clock.millis()
        val cursor = settings.data.first().lastIngestedTs
        val from = if (cursor == 0L) now - FIRST_RUN_LOOKBACK_MS else cursor + 1
        val raw = source.query(from, now)
            .filter { it.type in UsageEventType.KEPT }
            .sortedBy { it.ts } // stable: keeps the system's order for equal timestamps
        val excluded = excludedPackages.get()
        sampler.sampleAndStore()
        val stored = settings.data.first()

        var result = IngestResult(0, 0, false, cursor)
        db.withTransaction {
            val log = db.logDao()
            val newest = log.maxEventTs()
            val events = if (newest == null) raw else raw.filter { it.ts > newest }
            if (events.isEmpty()) return@withTransaction

            // Session state, rebuilt from the log itself rather than from DataStore.
            var session = log.latestScreenOn()
            var open = session != null && log.lastScreenEventType(session.id) != UsageEventType.SCREEN_NON_INTERACTIVE
            var lastResumed = session?.let { log.lastResumedPkg(it.id) }
            var lastLaunch = session?.let { log.lastLaunchPkg(it.id) }
            var ctx = session?.let { log.context(it.contextId) }

            val first = events.first()
            val gap = cursor > 0 && first.ts - cursor > GAP_MS && (
                (!open && first.type != UsageEventType.SCREEN_INTERACTIVE) ||
                    (open && first.type == UsageEventType.SCREEN_INTERACTIVE)
                )
            if (gap) {
                log.insertEvent(UsageEvent(0, cursor, UsageEventType.GAP_PKG, null, UsageEventType.GAP, session?.id ?: 0))
            }

            suspend fun openSession(ts: Long) {
                val snapshot = sessionContext(ts, stored, log)
                val contextId = log.insertContext(snapshot)
                val id = log.insertScreenOn(ScreenOn(0, ts, null, null, contextId, null))
                session = ScreenOn(id, ts, null, null, contextId, null)
                ctx = snapshot.copy(id = contextId)
                open = true
                lastResumed = null
                lastLaunch = null
            }

            val rows = ArrayList<UsageEvent>(events.size)
            var launches = 0
            for (e in events) {
                when (e.type) {
                    UsageEventType.SCREEN_INTERACTIVE -> openSession(e.ts)
                    UsageEventType.SCREEN_NON_INTERACTIVE -> if (session == null) openSession(e.ts)
                    else -> if (!open || session == null) openSession(e.ts)
                }
                val s = session!!
                rows += UsageEvent(0, e.ts, e.pkg, e.cls, e.type, s.id)
                when (e.type) {
                    UsageEventType.SCREEN_NON_INTERACTIVE -> open = false
                    UsageEventType.KEYGUARD_HIDDEN -> log.setUnlockTs(s.id, e.ts)
                    UsageEventType.ACTIVITY_RESUMED -> {
                        if (e.pkg !in excluded && e.pkg != lastResumed) {
                            val launch = Launch(0, e.ts, e.pkg, null, LaunchSource.OTHER, null, s.id, false)
                            val id = log.insertLaunch(launch)
                            counts.apply(db.countDao(), launch.copy(id = id), ctx!!, lastLaunch)
                            lastLaunch = e.pkg
                            launches++
                        }
                        lastResumed = e.pkg
                    }
                }
            }
            log.insertEvents(rows)
            result = IngestResult(rows.size, launches, gap, maxOf(cursor, events.last().ts))
        }
        // Advance the cursor only after the commit.
        if (result.cursor != cursor) {
            settings.updateData { it.toBuilder().setLastIngestedTs(result.cursor).build() }
        }
        result
    }

    /**
     * Context for a screen session found in the log. Time fields come from the session start;
     * motion from the stored transitions; place, headphones, charging and ringer from the nearest
     * live sample within 15 minutes, if there is one.
     */
    private suspend fun sessionContext(ts: Long, s: AugurSettings, log: com.muthukumar.augur.core.data.LogDao): ContextSnapshot {
        val live = log.nearestContext(ts, LIVE_SAMPLE_WINDOW_MS)
        return ContextSnapshot(
            ts = ts,
            hourOfWeek = HourOfWeek.of(ts, zone),
            isWeekend = HourOfWeek.isWeekend(ts, zone),
            placeId = live?.placeId,
            motion = motionAt(ts, s),
            headphones = live?.headphones ?: false,
            charging = live?.charging ?: false,
            ringer = live?.ringer ?: RINGER_UNKNOWN,
            prevPkg = null,
            modeId = null,
        )
    }

    companion object {
        const val GAP_MS = 60 * 60 * 1000L
        const val FIRST_RUN_LOOKBACK_MS = 7L * 24 * 60 * 60 * 1000
        const val LIVE_SAMPLE_WINDOW_MS = 15 * 60 * 1000L
        const val RINGER_UNKNOWN = -1

        fun motionAt(ts: Long, s: AugurSettings): Motion {
            val current = s.motion.toMotion()
            if (s.motionSinceTs == 0L) return Motion.UNKNOWN
            return if (ts >= s.motionSinceTs) current else s.previousMotion.toMotion()
        }

        private fun String.toMotion(): Motion = Motion.entries.firstOrNull { it.name == this } ?: Motion.UNKNOWN
    }
}
