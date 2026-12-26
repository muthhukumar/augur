package com.muthukumar.augur.core.context

import android.util.Log
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.LinearModelRow
import com.muthukumar.augur.engine.RankerModel
import com.muthukumar.augur.engine.RankerTrainer
import com.muthukumar.augur.eval.RContext
import com.muthukumar.augur.eval.ReplayData
import com.muthukumar.augur.eval.ReplayHarness
import com.muthukumar.augur.eval.ReplayRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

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
    /** [onStart] hears how many launches it learns from, before the work begins. */
    suspend fun run(data: ReplayData, onStart: (Int) -> Unit = {}): LinearModelRow? = withContext(Dispatchers.Default) {
        val now = clock.millis()
        val choices = ReplayHarness(zone).points(data, now - ReplayRun.TRAIN_WINDOW_MS, now).map { it.toChoice() }
        if (choices.isEmpty()) return@withContext null
        onStart(choices.size)
        val row = LinearModelRow(0, RankerTrainer.train(choices).encode(), now, null, choices.size)
        row.copy(version = db.learnDao().insertModel(row)).also { Log.i("AugurRanker", "trained on ${choices.size} launches, v${it.version}") }
    }
}

/** What learning is doing, as it happens. */
sealed interface LearnStep {
    /** Reading the log. */
    data object Reading : LearnStep
    /** Fitting the weights to [launches] apps you looked for on home. */
    data class Fitting(val launches: Int) : LearnStep
    /** Replaying the last week, once with what was learned before it and once by habit alone. */
    data object Checking : LearnStep
    /** The check's result: the share of [launches] that would have been in the row, by [learned] and by [habit]. */
    data class Done(val learned: Double, val habit: Double, val launches: Int, val habitOnly: Boolean) : LearnStep
}

/**
 * The weekly job (charging + idle): train the ranker on the last 8 weeks, then check it against habit
 * on the last one. "Learn now" in Settings runs the same.
 */
class WeeklyLearning @Inject constructor(
    private val inputs: ReplayInputs,
    private val training: RankerTrainingJob,
    private val replay: ReplayRunner,
    private val db: AugurDatabase,
) {
    suspend fun run(onStep: (LearnStep) -> Unit = {}): LearnStep.Done {
        onStep(LearnStep.Reading)
        val data = inputs.load()
        val model = runCatching { training.run(data) { onStep(LearnStep.Fitting(it)) } }.onFailure { Log.e(TAG, "training failed", it) }.getOrNull()
        onStep(LearnStep.Checking)
        val report = replay.run(data = data)
        val learned = report.metrics(ReplayRun.LEARNED)
        if (model != null) db.learnDao().setReplayTop4(model.version, learned.takeIf { it.n > 0 }?.onRow)
        return LearnStep.Done(learned.onRow, report.metrics(ReplayRun.HABIT).onRow, learned.n, report.habitOnly).also(onStep)
    }

    private companion object { const val TAG = "AugurWeekly" }
}
