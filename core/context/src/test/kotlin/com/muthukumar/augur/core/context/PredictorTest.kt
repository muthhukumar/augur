package com.muthukumar.augur.core.context

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.AugurSettingsSerializer
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LinearModelRow
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.ScreenOn
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageSeed
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Filters
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.RankerModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The ranker over the stored log: read once, then kept up to date with what was added. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PredictorTest {
    private val zone = ZoneOffset.UTC
    private lateinit var db: AugurDatabase
    private lateinit var settings: SettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File

    /** Monday 2026-11-23 08:00 UTC. */
    private val t0 = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private val apps = listOf("chat", "mail", "maps", "music")

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AugurDatabase::class.java).build()
        dir = kotlin.io.path.createTempDirectory("augur-predictor").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        settings = DataStoreFactory.create(AugurSettingsSerializer, scope = scope) { File(dir, "settings.pb") }
    }

    @After fun tearDown() {
        db.close()
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun predictor() = Predictor(db, settings, ModelStore(db), Clock.fixed(Instant.ofEpochMilli(t0), zone), zone)

    /** A screen session at [place] in which [pkgs] were opened from the row. */
    private suspend fun session(ts: Long, place: Long?, vararg pkgs: String) {
        val log = db.logDao()
        val ctx = log.insertContext(ContextSnapshot(0, ts, HourOfWeek.of(ts, zone), false, place, Motion.STILL, false, false, 2, null))
        val so = log.insertScreenOn(ScreenOn(0, ts, ts, ts, ctx))
        pkgs.forEachIndexed { i, p -> log.insertLaunch(Launch(0, ts + i * 60_000L, p, null, LaunchSource.PREDICTION_ROW, 1, so, true)) }
    }

    private suspend fun Predictor.scores(ts: Long, place: Long?): Map<String, Double> {
        refresh()
        val ctx = ContextSnapshot(0, ts, HourOfWeek.of(ts, zone), false, place, Motion.STILL, false, false, 2, null).toCtx()
        return row(ctx, apps.map { Cand(it) }, emptySet(), policy(), Filters(), emptyList())!!.ranked.associate { it.cand.key to it.p }
    }

    @Test fun `an app in the dock is ranked but never suggested`() = runBlocking {
        for (d in 0 until 5) session(t0 + d * 24 * hour, 1, "mail", "chat")
        val p = predictor().apply { refresh() }
        val ctx = ContextSnapshot(0, t0 + 5 * 24 * hour, HourOfWeek.of(t0, zone), false, 1, Motion.STILL, false, false, 2, null).toCtx()
        val (ranked, row) = p.row(ctx, apps.map { Cand(it) }, setOf("mail"), p.policy(), Filters(), emptyList())!!
        assertEquals("mail", ranked.first().cand.key)
        assertEquals("chat", row.keys.first())
        assertEquals(false, "mail" in row.keys || row.more.any { it.cand.key == "mail" })
    }

    @Test fun `launches added later count the same as if they had been there from the start`() = runBlocking {
        val kept = predictor()
        for (d in 0 until 6) {
            session(t0 + d * 24 * hour, 1, "mail", "chat")
            session(t0 + d * 24 * hour + 10 * hour, 2, "music", "maps")
            kept.scores(t0 + d * 24 * hour + 11 * hour, 2) // reads what was added
        }
        val now = t0 + 6 * 24 * hour
        assertEquals(predictor().scores(now, 1), kept.scores(now, 1))
        assertEquals("mail", kept.scores(now, 1).maxBy { it.value }.key)
    }

    @Test fun `a place found late counts once the log is read again`() = runBlocking {
        for (d in 0 until 5) {
            session(t0 + d * 24 * hour, null, "maps")
            session(t0 + d * 24 * hour + 1_000, 2, "chat")
        }
        val p = predictor()
        val now = t0 + 5 * 24 * hour
        val before = p.scores(now, 1)
        assertEquals(5, db.logDao().fillPlace(1, t0))
        p.invalidate()
        val after = p.scores(now, 1)
        assert(after.getValue("maps") > before.getValue("maps")) { "$before → $after" }
    }

    @Test fun `usage from before the log ranks an app until it is launched`() = runBlocking {
        db.seedDao().insert(listOf(UsageSeed("music", 10.0, t0 - hour), UsageSeed("maps", 1.0, t0 - hour)))
        assertEquals(listOf("music", "maps"), predictor().scores(t0, null).entries.sortedByDescending { it.value }.take(2).map { it.key })
        // Two weeks on, only chat has been used: the old usage doesn't outlive it.
        for (d in 0 until 14) session(t0 + d * 24 * hour, null, "chat")
        assertEquals("chat", predictor().scores(t0 + 14 * 24 * hour, null).maxBy { it.value }.key)
    }

    @Test fun `a model saved by an older version gives way to the shipped weights`() = runBlocking {
        assertSame(RankerModel.SHIPPED, ModelStore(db).latest())
        db.learnDao().insertModel(LinearModelRow(0, byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0), t0, null, 9))
        assertSame(RankerModel.SHIPPED, ModelStore(db).latest())
        val mine = RankerModel(DoubleArray(RankerModel.SHIPPED.weights.size) { it.toDouble() })
        db.learnDao().insertModel(LinearModelRow(0, mine.encode(), t0, null, 9))
        assertEquals(mine.weights.toList(), ModelStore(db).latest().weights.toList())
    }
}
