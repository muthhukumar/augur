package com.muthukumar.augur.core.context

import android.util.Log
import androidx.room.withTransaction
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.LinearModelRow
import com.muthukumar.augur.core.data.Mode
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.engine.DaysKind
import com.muthukumar.augur.engine.ModeDetector
import com.muthukumar.augur.engine.ModeLaunch
import com.muthukumar.augur.engine.ModeSession
import com.muthukumar.augur.engine.RankerModel
import com.muthukumar.augur.engine.RankerTrainer
import com.muthukumar.augur.engine.Signature
import com.muthukumar.augur.eval.RContext
import com.muthukumar.augur.eval.ReplayData
import com.muthukumar.augur.eval.ReplayHarness
import com.muthukumar.augur.eval.ReplayRun
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** `ModeDetector.match(snapshot)` for the context sampler and ingestion: confirmed modes only. */
fun interface ModeMatcher {
    fun match(hourOfWeek: Int, placeId: Long?, motion: Motion): Long?
}

/** Modes from the database, kept in memory so matching on the main path costs nothing. */
@Singleton
class ModeRepository @Inject constructor(db: AugurDatabase, @AppScope scope: CoroutineScope) : ModeMatcher {
    val modes: StateFlow<List<Mode>> = db.learnDao().modes().stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun match(hourOfWeek: Int, placeId: Long?, motion: Motion): Long? {
        val confirmed = modes.value.filter { it.confirmed }.mapNotNull { m -> Signature.parse(m.signature)?.let { m.id to it } }
        return ModeDetector.match(hourOfWeek, placeId, motion.name, confirmed)
    }

    fun mode(id: Long?): Mode? = id?.let { i -> modes.value.firstOrNull { it.id == i } }
}

/** Raw rows → replay's input, the same on the phone and in the CLI (`SqliteSource.read`). */
class ReplayInputs @Inject constructor(private val db: AugurDatabase) {
    suspend fun load(): ReplayData = withContext(Dispatchers.IO) {
        val log = db.logDao()
        val launches = log.allLaunches().map { it.toReplay() }
        val contexts = log.sessionContexts().associate { it.screenOnId to RContext(it.placeId, it.motion.name, it.headphones, it.charging) }
        ReplayData(launches, contexts)
    }
}

/** The newest trained ranker, read once per training; the one Augur ships with until the first training on this phone. */
@Singleton
class ModelStore @Inject constructor(private val db: AugurDatabase) {
    private val mutex = Mutex()
    private var cached: Pair<Long?, RankerModel>? = null

    suspend fun latest(): RankerModel = mutex.withLock {
        val v = db.learnDao().latestModelVersion()
        cached?.takeIf { it.first == v }?.second ?: withContext(Dispatchers.IO) {
            // A model trained on other signals (an older Augur) decodes to null: the shipped one ranks until the next training.
            db.learnDao().latestModel()?.let { RankerModel.decode(it.weights) } ?: RankerModel.SHIPPED
        }.also { cached = v to it }
    }
}

/** The weekly training: fits the ranker's weights to the launches you looked for in the last 8 weeks. */
class RankerTrainingJob @Inject constructor(private val db: AugurDatabase, private val clock: Clock, private val zone: ZoneId) {
    suspend fun run(data: ReplayData): LinearModelRow? = withContext(Dispatchers.Default) {
        val now = clock.millis()
        val choices = ReplayHarness(zone).points(data, now - ReplayRun.TRAIN_WINDOW_MS, now).map { it.toChoice() }
        if (choices.isEmpty()) return@withContext null
        val row = LinearModelRow(0, RankerTrainer.train(choices).encode(), now, null, choices.size)
        row.copy(version = db.learnDao().insertModel(row)).also { Log.i("AugurRanker", "trained on ${choices.size} launches, v${it.version}") }
    }
}

/**
 * The weekly `ModeDetector` run: qualifying routines become proposals (unless declined or already
 * modes), proposals that no longer qualify are dropped, and the summary goes to Settings.
 */
class ModeDetectionJob @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    suspend fun run() = withContext(Dispatchers.Default) {
        val now = clock.millis()
        val from = now - LOOKBACK_MS
        val log = db.logDao()
        val sessions = log.sessionsSince(from).map { ModeSession(it.screenOnId, it.ts, it.hourOfWeek, it.placeId, it.motion.name) }
        val launches = log.launchKeysSince(from).map { ModeLaunch(it.screenOnId, it.key) }
        val detection = ModeDetector(zone).detect(sessions, launches, now)
        val declined = settings.data.first().modeDeclinedList.toSet()
        val places = db.placeDao().allPlaces().associate { it.id to it.name }
        val learn = db.learnDao()
        val qualifying = detection.qualifying.filter { it.signature.encode() !in declined }
        db.withTransaction {
            for (c in qualifying) {
                val sig = c.signature.encode()
                if (learn.modeBySignature(sig) == null) {
                    learn.insertMode(Mode(0, defaultName(c.signature, places), sig, c.days.name, emptyList(), null, false, now, null))
                }
            }
            learn.deleteStaleProposals(qualifying.map { it.signature.encode() } + "")
        }
        settings.updateData { it.toBuilder().setModeDetectionTs(now).setModeDetectionSummary(detection.summary).build() }
        Log.i(TAG, "modes: ${detection.summary}")
        detection
    }

    companion object {
        private const val TAG = "AugurModes"
        /** The 3 complete weeks plus the current one. */
        const val LOOKBACK_MS = 4L * 7 * 24 * 60 * 60 * 1000

        /** A starting name; editable in Settings → Places and modes. */
        fun defaultName(sig: Signature, places: Map<Long, String?>): String {
            sig.placeId?.let { places[it] }?.let { return it }
            return when (sig.motion) {
                "VEHICLE" -> "Commute"
                "WALKING", "RUNNING", "BICYCLE" -> "On the move"
                else -> when (sig.block * 2) {
                    in 5..10 -> "Morning"
                    in 11..16 -> "Daytime"
                    in 17..20 -> "Evening"
                    else -> "Night"
                }
            }
        }

        /** "Weekdays 09–11 · Office". */
        fun label(mode: Mode, placeName: (Long) -> String?): String {
            val sig = Signature.parse(mode.signature) ?: return mode.name
            val days = runCatching { DaysKind.valueOf(mode.daysKind).label }.getOrDefault("Daily")
            val where = sig.placeId?.let { placeName(it) ?: "Place $it" } ?: motionLabel(sig.motion)
            return "$days ${sig.hours()} · $where"
        }

        private fun motionLabel(m: String) = when (m) {
            "VEHICLE" -> "In a vehicle"
            "WALKING" -> "Walking"
            "RUNNING" -> "Running"
            "BICYCLE" -> "On a bike"
            else -> "Anywhere"
        }
    }
}

/**
 * The weekly job (charging + idle): train the ranker on the last 8 weeks, check it against habit on
 * the last one, then look for routines. "Run now" in the logger runs the same.
 */
class WeeklyLearning @Inject constructor(
    private val inputs: ReplayInputs,
    private val training: RankerTrainingJob,
    private val replay: ReplayRunner,
    private val modes: ModeDetectionJob,
    private val tiles: TileReplayJob,
    private val db: AugurDatabase,
) {
    suspend fun run() {
        val data = inputs.load()
        val model = runCatching { training.run(data) }.onFailure { Log.e(TAG, "training failed", it) }.getOrNull()
        val report = replay.run(data = data)
        if (model != null) db.learnDao().setReplayTop4(model.version, report.metrics(ReplayRun.LEARNED).takeIf { it.n > 0 }?.onRow)
        runCatching { tiles.run(data) }.onFailure { Log.e(TAG, "tile replay failed", it) }
        runCatching { modes.run() }.onFailure { Log.e(TAG, "mode detection failed", it) }
    }

    private companion object { const val TAG = "AugurWeekly" }
}

/**
 * Measures the quick actions (launcher step 4): replays them over the held-out week ([TileReplay])
 * and stores the numbers Settings shows. It no longer hides them: that is the user's switch.
 */
class TileReplayJob @Inject constructor(
    private val db: AugurDatabase,
    private val settings: com.muthukumar.augur.core.data.SettingsStore,
    private val clock: java.time.Clock,
    private val zone: java.time.ZoneId,
) {
    suspend fun run(data: ReplayData): com.muthukumar.augur.eval.TileReport = withContext(Dispatchers.Default) {
        val s = settings.data.first()
        val uses = db.logDao().tileUsesAfter(0).map { com.muthukumar.augur.eval.RTile(it.id, it.ts, it.tile, it.screenOnId) }
        val now = clock.millis()
        val catalog = Tile.entries.map { it.id }.filter { it !in s.tiles.hiddenList }
        val report = com.muthukumar.augur.eval.TileReplay(zone)
            .run(data, uses, catalog, com.muthukumar.augur.eval.Window.endingAt(now, ReplayRunner.HOLDOUT_MS), TileRanker.max(s))
        val summary = com.muthukumar.augur.eval.TileReplay.summary(report)
        settings.updateData { st ->
            st.toBuilder().setTiles(st.tiles.toBuilder().setReason(summary).setHitRate(report.hitRate).setUses(report.uses).setReplayTs(now)).build()
        }
        Log.i("AugurTiles", "tile replay: $report → $summary")
        report
    }
}
