package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.PlaceObservation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the phone is doing now. Nothing here waits for a location fix (it can take seconds, and the
 * row waits for this sample): a sample is taken with the place known so far, and when the place is
 * found a moment later it is written into the samples that lack it.
 */
@Singleton
class ContextSampler @Inject constructor(
    private val wifi: WifiTracker,
    private val home: HomeVisibility,
    private val location: LocationReader,
    private val device: DeviceSignals,
    private val motion: MotionState,
    private val places: PlaceRepository,
    private val log: LogDao,
    private val hasher: SenderHasher,
    private val meetings: Meetings,
    private val clock: Clock,
    private val zone: ZoneId,
    private val predictor: Predictor,
    @AppScope private val scope: CoroutineScope,
) : LiveSampler {

    private data class CachedPlace(val placeId: Long, val at: Long)
    @Volatile private var cached: CachedPlace? = null
    @Volatile private var finding: Job? = null

    /** The place read less than 10 minutes ago, or null. */
    fun place(now: Long = clock.millis()): Long? = cached?.takeIf { now - it.at < PLACE_CACHE_MS }?.placeId

    fun snapshot(prevPkg: String?): ContextSnapshot = build(clock.millis(), place(), prevPkg)

    override suspend fun sampleAndStore(): ContextSnapshot {
        val now = clock.millis()
        val meeting = meetings.around(now)
        val snapshot = build(now, place(now) ?: wifi.bssid?.let { refreshPlace() }, prevPkg = null).copy(
            bluetooth = device.bluetooth()?.let { hasher.hash("bluetooth", it) },
            busyUntilTs = meeting?.busyUntil,
            nextEventTs = meeting?.nextStart,
        )
        if (snapshot.placeId == null) findPlace(now)
        return snapshot.copy(id = log.insertContext(snapshot))
    }

    /** Looks for the place in the background and gives it to the samples taken since just before [since]. */
    private fun findPlace(since: Long) {
        if (!foreground() || finding?.isActive == true) return
        finding = scope.launch {
            delay(WIFI_SETTLE_MS) // home became visible a moment ago: the Wi-Fi callback says where we are, cheaper than a fix
            val found = refreshPlace() ?: return@launch
            if (log.fillPlace(found, since - SAME_VISIT_MS) > 0) predictor.invalidate()
        }
    }

    /** Wi-Fi first; a fused fix only while home is visible. */
    private suspend fun refreshPlace(): Long? {
        val now = clock.millis()
        val bssid = wifi.bssid
        val placeId = if (bssid != null) {
            places.record(PlaceObservation(0, now, bssid, null, null, null))
            places.placeFor(bssid, null, null)
        } else if (foreground()) {
            location.current()?.let { fix ->
                places.record(PlaceObservation(0, now, null, fix.latitude, fix.longitude, fix.accuracy))
                places.placeFor(null, fix.latitude, fix.longitude)
            }
        } else {
            null
        }
        // Only a resolved place is cached, so a foreground sample retries after a blind background one.
        if (placeId != null) cached = CachedPlace(placeId, now)
        return placeId
    }

    private fun build(now: Long, placeId: Long?, prevPkg: String?) = ContextSnapshot(
        ts = now,
        hourOfWeek = HourOfWeek.of(now, zone),
        isWeekend = HourOfWeek.isWeekend(now, zone),
        placeId = placeId,
        motion = motion.current(),
        headphones = device.headphones(),
        charging = device.charging(),
        ringer = device.ringer(),
        prevPkg = prevPkg,
    )

    private fun foreground() = home.visible

    private companion object {
        const val PLACE_CACHE_MS = 10 * 60 * 1000L
        const val WIFI_SETTLE_MS = 400L
        /** A screen session starts shortly before home samples it, at the same place. */
        const val SAME_VISIT_MS = 2 * 60 * 1000L
    }
}
