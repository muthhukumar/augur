package com.muthukumar.augur.core.context

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.ExperimentArm
import com.muthukumar.augur.core.data.Feedback
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HomeLayouts
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.RankerState
import com.muthukumar.augur.core.data.stickiness
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.ContextBucket
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Filters
import com.muthukumar.augur.engine.Ranked
import com.muthukumar.augur.engine.RankedBy
import com.muthukumar.augur.engine.Ranker
import com.muthukumar.augur.engine.RankerModel
import com.muthukumar.augur.engine.Row
import com.muthukumar.augur.engine.RowConfig
import com.muthukumar.augur.engine.RowRanker
import com.muthukumar.augur.engine.UsageLog
import com.muthukumar.augur.eval.RLaunch
import com.muthukumar.augur.eval.ReplayData
import com.muthukumar.augur.eval.ReplayHarness
import com.muthukumar.augur.eval.ReplayReport
import com.muthukumar.augur.eval.ReplayRun
import com.muthukumar.augur.eval.Window
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** How the row is ranked now: with what Augur learned ([model]), or by habit alone (null). */
data class RowPolicy(val model: RankerModel?, val config: RowConfig) {
    val rankedBy: RankedBy get() = if (model == null) RankedBy.HABIT else RankedBy.LEARNED
}

/**
 * Ranks the row from the launches of the last 8 weeks, which it keeps in memory. The log is read from
 * the database once; after that only the launches added since are read, so a launch costs a ranking
 * nothing but itself.
 */
@Singleton
class Predictor @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val models: ModelStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val mutex = Mutex()
    private var ranker: Ranker? = null
    private var lastId = 0L
    private var launches = 0
    private var skipped = 0
    private val places = HashMap<Long, Long?>()

    /** Forget the log in memory (rows were deleted, or places filled in). */
    suspend fun invalidate() = mutex.withLock { ranker = null }

    /**
     * How the row is ranked at this moment: by habit in an experiment's A weeks and while the weekly
     * check says habit does better, otherwise with the weights learned on this phone (or the shipped
     * ones until the first training).
     */
    suspend fun policy(): RowPolicy {
        val s = settings.data.first()
        val habit = s.ranker.habitOnly || s.armAt(clock.millis()) == ExperimentArm.A
        return RowPolicy(if (habit) null else models.latest(), RowConfig(stickiness = s.stickiness(), slots = HomeLayouts.of(s).rowSlots))
    }

    /** Reads the launches added since the last call. Call before [row] when there may be new ones. */
    suspend fun refresh() = mutex.withLock {
        val log = db.logDao()
        val count = log.launchCount()
        val nonLaunch = log.nonLaunchCount()
        val current = ranker
        when {
            current == null || count < launches || nonLaunch != skipped -> ranker = Ranker(load())
            count != launches -> add(current.log, log.launchesAfter(lastId))
        }
        launches = count
        skipped = nonLaunch
    }

    /**
     * Ranks [cands] and builds the row. It reads memory only (about 2 ms for a phone full of apps), so
     * home can rank at the moment it is shown. Null while the log isn't loaded or is being refreshed.
     */
    fun row(ctx: Ctx, cands: List<Cand>, policy: RowPolicy, filters: Filters, previous: List<String?>): Pair<List<Ranked>, Row>? {
        if (!mutex.tryLock()) return null
        android.os.Trace.beginSection("Augur.rank")
        try {
            val ranked = (ranker ?: return null).rank(ctx, cands, policy.model)
            return ranked to RowRanker(policy.config).rank(ranked, filters, previous, justUsed = ctx.prevPkg)
        } finally {
            android.os.Trace.endSection()
            mutex.unlock()
        }
    }

    private suspend fun load(): UsageLog = withContext(Dispatchers.IO) {
        val log = UsageLog(zone)
        db.seedDao().all().forEach { log.seed(it.pkg, it.count, it.lastTs) }
        places.clear()
        db.logDao().sessionContexts().forEach { places[it.screenOnId] = it.placeId }
        lastId = 0
        add(log, db.logDao().allLaunches())
        log
    }

    private suspend fun add(log: UsageLog, rows: List<Launch>) {
        for (l in rows) {
            val place = if (l.screenOnId in places) places[l.screenOnId] else {
                db.logDao().screenOn(l.screenOnId)?.let { db.logDao().context(it.contextId)?.placeId }.also { places[l.screenOnId] = it }
            }
            log.add(l.toReplay().toUse(place))
            lastId = maxOf(lastId, l.id)
        }
    }
}

/** A stored launch as replay and the ranker read it. */
fun Launch.toReplay() = RLaunch(id, ts, pkg, screenOnId, homeOriginated, shortcutId, source.name)

/**
 * One-tap corrections and the filters they produce (spec: `RowRanker` step 1). NOT_NOW hides an
 * app in this context bucket for 2 hours; two BOUNCEs in a row (step 5) for half an hour;
 * NEVER_HERE hides it at this place for good.
 */
class Corrections @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /**
     * [key] is the candidate key (a package, or `pkg/shortcutId`). [ctx] is the context the row was
     * ranked in: it is stored and the `Feedback` row points at it, so the NOT_NOW bucket is the
     * row's own (the screen session's stored context can name a different place).
     */
    suspend fun notNow(key: String, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.NOT_NOW, key, null, id))
    }

    /** "Pin to dock" from the row: a PIN row for the app (the dock slot itself is the caller's). */
    suspend fun pin(pkg: String, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.PIN, pkg, null, id))
    }

    /** Step 5 idea 2: [key] was tapped in [slot] and left at once. Twice in a row hides it ([Bounce.hidden]). */
    suspend fun bounce(key: String, slot: Int, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.BOUNCE, key, null, id, slot = slot))
    }

    suspend fun neverHere(key: String, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.NEVER_HERE, key, null, id))
        val pkg = key
        val placeId = ctx.placeId ?: return
        val home = db.homeDao()
        val meta = home.appMeta(pkg) ?: AppMeta(pkg, pkg, 0L, null, false, emptyList())
        if (placeId !in meta.excludedPlaces) home.upsertAppMeta(meta.copy(excludedPlaces = meta.excludedPlaces + placeId))
    }

    suspend fun filters(ctx: Ctx): Filters {
        val log = db.logDao()
        val meta = db.homeDao().appMetaList()
        val bucket = ContextBucket.of(ctx.hourOfWeek, ctx.placeId)
        val recent = log.feedbackSince(ctx.ts - Filters.NOT_NOW_MS)
            .filter { (it.kind == FeedbackKind.NOT_NOW || it.kind == FeedbackKind.BOUNCE) && it.pkg != null }
            .filter { f -> log.context(f.contextId)?.let { ContextBucket.of(HourOfWeek.of(f.ts, zone), it.placeId) } == bucket }
        val bounced = recent.filter { it.kind == FeedbackKind.BOUNCE }.map { it.pkg!! to it.ts }
        val notNow = recent.filter { it.kind == FeedbackKind.NOT_NOW }.mapNotNull { it.pkg }.toSet() +
            com.muthukumar.augur.engine.Bounce.hidden(bounced, ctx.ts)
        return Filters(
            focusActive = focusActive(settings.data.first(), ctx.ts),
            focusTagged = meta.filter { it.focusTagged }.map { it.pkg }.toSet(),
            neverHere = if (ctx.placeId == null) emptySet() else meta.filter { ctx.placeId in it.excludedPlaces }.map { it.pkg }.toSet(),
            notNow = notNow,
        )
    }

    private fun focusActive(s: AugurSettings, ts: Long): Boolean {
        val t = Instant.ofEpochMilli(ts).atZone(zone)
        val f = s.focusDaysList.firstOrNull { it.day == t.dayOfWeek.value - 1 && it.enabled } ?: return false
        return t.hour * 60 + t.minute in f.startMin until f.endMin
    }
}

/** What the row would show right now, for the debug screen. */
data class LiveRanking(val ctx: Ctx, val policy: RowPolicy, val ranked: List<Ranked>, val row: Row, val filters: Filters)

class LivePrediction @Inject constructor(
    private val predictor: Predictor,
    private val corrections: Corrections,
    private val catalog: AppCatalog,
    private val sampler: ContextSampler,
    private val db: AugurDatabase,
) {
    suspend fun now(): LiveRanking? {
        val session = db.logDao().latestScreenOn()
        val prev = session?.let { db.logDao().lastLaunchPkg(it.id) }
        val ctx = sampler.snapshot(prev).toCtx()
        val docked = db.homeDao().appMetaList().filter { it.pinnedSlot != null }.map { it.pkg }.toSet()
        val cands = catalog.apps.value.map { it.pkg }.distinct().filter { it !in docked }.sorted().map { Cand(it) }
        val filters = corrections.filters(ctx)
        val policy = predictor.policy()
        predictor.refresh()
        val (ranked, row) = predictor.row(ctx, cands, policy, filters, previous = emptyList()) ?: return null
        return LiveRanking(ctx, policy, ranked, row, filters)
    }
}

fun ContextSnapshot.toCtx() = Ctx(ts, hourOfWeek, isWeekend, placeId, motion.name, headphones, charging, prevPkg)

/**
 * The weekly check on the phone: replays the last week with a ranker trained on what came before it,
 * stores the numbers, and lets habit rank the row when it would have done better.
 */
@Singleton
class ReplayRunner @Inject constructor(
    private val db: AugurDatabase,
    private val inputs: ReplayInputs,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val mutex = Mutex()

    suspend fun run(holdoutMs: Long = HOLDOUT_MS, data: ReplayData? = null): ReplayReport = mutex.withLock {
        val input = data ?: inputs.load()
        val now = clock.millis()
        val slots = HomeLayouts.of(settings.data.first()).rowSlots
        val report = withContext(Dispatchers.Default) { ReplayRun(ReplayHarness(zone)).run(input, Window.endingAt(now, holdoutMs), slots) }
        db.evalDao().insertResults(
            report.rows.map {
                ReplayResult(0, now, it.label, "HOME", it.metrics.top1, it.metrics.onRow, it.metrics.mrr, it.metrics.n, report.window.start, report.window.end, it.metrics.rest)
            },
        )
        settings.updateData {
            it.toBuilder().setRanker(RankerState.newBuilder().setHabitOnly(report.habitOnly).setReason(report.reason).setCheckedTs(now)).build()
        }
        Log.i(TAG, "replay: ${report.reason}")
        report
    }

    companion object {
        private const val TAG = "AugurReplay"
        /** "the latest held-out week". */
        const val HOLDOUT_MS = 7L * 24 * 60 * 60 * 1000
    }
}

/** The weekly job, while the phone charges and is idle. */
@HiltWorker
class ReplayWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val weekly: WeeklyLearning,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        weekly.run()
        return Result.success()
    }

    companion object {
        private const val NAME = "replay-weekly"
        fun schedule(context: Context) {
            val constraints = Constraints.Builder().setRequiresCharging(true).setRequiresDeviceIdle(true).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReplayWorker>(7, TimeUnit.DAYS).setConstraints(constraints).build(),
            )
        }
    }
}
