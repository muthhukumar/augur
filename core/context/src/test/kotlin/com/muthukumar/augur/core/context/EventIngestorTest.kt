package com.muthukumar.augur.core.context

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.AugurSettingsSerializer
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.CountUpdater
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.RebuildCountsUseCase
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEventType.ACTIVITY_PAUSED
import com.muthukumar.augur.core.data.UsageEventType.ACTIVITY_RESUMED
import com.muthukumar.augur.core.data.UsageEventType.GAP
import com.muthukumar.augur.core.data.UsageEventType.KEYGUARD_HIDDEN
import com.muthukumar.augur.core.data.UsageEventType.SCREEN_INTERACTIVE
import com.muthukumar.augur.core.data.UsageEventType.SCREEN_NON_INTERACTIVE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Spec: Testing → Data layer (Robolectric). The database here is plain Room on Robolectric's
 * SQLite: SQLCipher ships only Android-ABI native libraries, so the encryption test runs as an
 * instrumented test instead (`EncryptedDatabaseTest`, approved deviation).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class EventIngestorTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AugurDatabase
    private lateinit var settings: SettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File

    /** Monday 2026-11-23 08:00 UTC. */
    private val t0 = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli()
    private val min = 60_000L
    private val hour = 60 * min

    private val log = mutableListOf<RawUsageEvent>()
    private var now = t0
    private val source = UsageEventSource { from, to -> log.filter { it.ts in from until to } }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AugurDatabase::class.java).build()
        dir = createTempDirectory()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        settings = DataStoreFactory.create(AugurSettingsSerializer, scope = scope) { File(dir, "settings.pb") }
    }

    @After fun tearDown() {
        db.close()
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun ingestor(clockAt: Long = now) = EventIngestor(
        db = db,
        settings = settings,
        source = source,
        excludedPackages = { setOf("com.muthukumar.augur", "home.launcher") },
        sampler = LiveSampler {
            val s = ContextSnapshot(0, now, HourOfWeek.of(now, zone), false, 7L, Motion.STILL, true, false, 2, null, null)
            s.copy(id = db.logDao().insertContext(s))
        },
        counts = CountUpdater(zone),
        clock = Clock.fixed(Instant.ofEpochMilli(clockAt), zone),
        zone = zone,
    )

    private fun ev(ts: Long, type: Int, pkg: String = "android") = RawUsageEvent(ts, pkg, null, type).also { log += it }

    /** Screen on, unlock, home, then each app in turn (2 min apart), then screen off. */
    private fun session(start: Long, vararg apps: String): Long {
        ev(start, SCREEN_INTERACTIVE)
        ev(start + 1_000, KEYGUARD_HIDDEN)
        ev(start + 2_000, ACTIVITY_RESUMED, "home.launcher")
        var t = start + 3_000
        for (app in apps) {
            ev(t - 500, ACTIVITY_PAUSED, "home.launcher")
            ev(t, ACTIVITY_RESUMED, app)
            ev(t + 60_000, ACTIVITY_PAUSED, app)
            ev(t + 60_500, ACTIVITY_RESUMED, "home.launcher")
            t += 2 * min
        }
        ev(t, SCREEN_NON_INTERACTIVE)
        return t
    }

    private fun counts() = runBlocking {
        val c = db.countDao()
        Triple(c.allAppCounts(), c.allTransitions(), c.allFeatures())
    }

    @Test fun ingestionIsIdempotent() = runBlocking {
        session(t0, "maps", "mail", "maps")
        now = t0 + hour
        val first = ingestor().ingest()
        assertEquals(3, first.launches)

        val events = db.logDao().eventCount()
        val launches = db.logDao().launchCount()
        val countsBefore = counts()

        // Same window again: nothing new.
        val second = ingestor().ingest()
        assertEquals(0, second.inserted)

        // DataStore cursor lost after a committed insert (crash between commit and cursor write).
        settings.updateData { it.toBuilder().setLastIngestedTs(t0 - 1).build() }
        val third = ingestor().ingest()
        assertEquals(0, third.inserted)

        assertEquals(events, db.logDao().eventCount())
        assertEquals(launches, db.logDao().launchCount())
        assertEquals(countsBefore, counts())
    }

    @Test fun launchesCarryTheirContextAndPrevApp() = runBlocking {
        session(t0, "maps", "mail")
        now = t0 + 5 * min // live sample within 15 min of the screen-on
        ingestor().ingest()

        val rows = db.logDao().launchesSince(0).first().sortedBy { it.ts }
        assertEquals(listOf("maps", "mail"), rows.map { it.pkg })
        assertTrue(rows.all { it.source == LaunchSource.OTHER })
        assertEquals(listOf(null, "maps"), rows.map { it.prevPkg })
        assertEquals(HourOfWeek.of(t0, zone), rows[0].screenOnHourOfWeek)
        assertEquals(7L, rows[0].placeId)
        assertTrue(rows[0].headphones)
        val screenOn = db.logDao().latestScreenOn()!!
        assertEquals(t0 + 1_000, screenOn.unlockTs)
    }

    @Test fun countsRebuiltFromRawTablesEqualLiveCounts() = runBlocking {
        // Several days, split across many ingestion runs, so live counts build up incrementally.
        var day = t0
        repeat(5) { d ->
            session(day, "maps", "mail", "chat")
            session(day + 3 * hour, "chat", "maps")
            now = day + hour
            ingestor().ingest()
            session(day + 10 * hour + d * min, "music", "maps", "music")
            now = day + 12 * hour
            ingestor().ingest()
            now = day + 20 * hour
            ingestor().ingest()
            day += 24 * hour
        }
        val live = counts()
        assertTrue(live.first.isNotEmpty() && live.second.isNotEmpty() && live.third.isNotEmpty())

        RebuildCountsUseCase(db, CountUpdater(zone))()
        assertEquals(live, counts())
    }

    @Test fun gapDetectionFiresOnSyntheticGap() = runBlocking {
        session(t0, "maps")
        now = t0 + 10 * min
        ingestor().ingest()

        // 3 h later the log resumes mid-session: no SCREEN_INTERACTIVE was seen, so screen-on
        // time went unrecorded.
        val later = t0 + 3 * hour
        ev(later, ACTIVITY_RESUMED, "mail")
        ev(later + min, SCREEN_NON_INTERACTIVE)
        now = later + 5 * min
        val r = ingestor().ingest()

        assertTrue(r.gap)
        val gaps = db.logDao().gapList()
        assertEquals(1, gaps.size)
        assertEquals(GAP, gaps.single().type)
    }

    @Test fun noGapForAQuietScreenOffPeriod() = runBlocking {
        session(t0, "maps")
        now = t0 + 10 * min
        ingestor().ingest()

        // Phone sat locked for 8 h, then a normal screen-on.
        session(t0 + 8 * hour, "mail")
        now = t0 + 9 * hour
        val r = ingestor().ingest()

        assertFalse(r.gap)
        assertTrue(db.logDao().gapList().isEmpty())
    }

    @Test fun excludedPackagesAndSameAppResumesAreNotLaunches() = runBlocking {
        ev(t0, SCREEN_INTERACTIVE)
        ev(t0 + 1_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        ev(t0 + 2_000, ACTIVITY_RESUMED, "maps")
        ev(t0 + 3_000, ACTIVITY_PAUSED, "maps")
        ev(t0 + 4_000, ACTIVITY_RESUMED, "maps") // another activity of the same app
        ev(t0 + 5_000, ACTIVITY_RESUMED, "home.launcher")
        ev(t0 + 6_000, ACTIVITY_RESUMED, "maps") // back to maps from home: a launch
        now = t0 + min
        val r = ingestor().ingest()
        assertEquals(2, r.launches)
    }

    private fun createTempDirectory(): File = kotlin.io.path.createTempDirectory("augur-test").toFile()
}
