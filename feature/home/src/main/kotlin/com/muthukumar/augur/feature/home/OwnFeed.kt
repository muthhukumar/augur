package com.muthukumar.augur.feature.home

import android.content.Context
import android.content.Intent
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.Braine
import com.muthukumar.augur.core.context.Fluency
import com.muthukumar.augur.core.context.Game
import com.muthukumar.augur.core.context.Parcel
import com.muthukumar.augur.core.context.Updated
import com.muthukumar.augur.core.context.Vocab
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.engine.UsualNight
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update

/** What he answered to a word. It stays on home, saying so, until he comes back. */
enum class Told { SAVING, KNEW, AGAIN, FAILED }

/** What his other apps add to home: [then] among his tasks, [last] with the apps that just arrived. */
class Own(val then: List<Now> = emptyList(), val last: List<Now> = emptyList())

/**
 * What Fluency, Braine and Parcel have for him: a word in his morning, a game in his evening until he has played one,
 * and an app that was updated, with what is new in it. Each is asked only when it could have something.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class OwnFeed @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val fluency: Fluency,
    private val braine: Braine,
    private val parcel: Parcel,
    private val catalog: AppCatalog,
    private val log: LogDao,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private class Answer(val word: Vocab, val told: Told)
    private val answer = MutableStateFlow<Answer?>(null)
    private val answeredTs = MutableStateFlow(0L)

    /** [visits] is when he came home, [nights] his usual one. */
    fun things(now: Flow<Long>, visits: Flow<Long>, nights: Flow<UsualNight>): Flow<Own> {
        val hours = combine(now, nights) { t, night -> Hours.at(t, night, zone) }.distinctUntilChanged()
        fun <T> during(part: (Hours) -> Boolean, ask: () -> Flow<T?>): Flow<T?> = hours.map(part).distinctUntilChanged().flatMapLatest { if (it) ask() else flowOf(null) }
        val word = combine(during(Hours::morning) { fluency.word(visits) }, answer, answeredTs, now) { word, said, at, t ->
            if (said != null) Now.Word(said.word, catalog.find(Fluency.PKG), said.told, day(t))
            else word?.takeIf { it.today < WORDS && t - at >= HOUR_MS }?.let { Now.Word(it, catalog.find(Fluency.PKG), null, day(t)) }
        }
        val game = combine(during(Hours::evening) { braine.game(visits) }, now) { game, t -> game?.takeIf { !it.played }?.let { Now.Play(it, catalog.find(Braine.PKG), day(t)) } }
        return combine(word.first(null), game.first(null), updated(now, visits).first(null)) { w, g, u -> Own(listOfNotNull(w, g), listOfNotNull(u)) }
    }

    /** The newest update he hasn't seen. Parcel is only asked when there was one. */
    private fun updated(now: Flow<Long>, visits: Flow<Long>): Flow<Now?> {
        val fresh = now.flatMapLatest { t -> log.updatedApps(t - DAY_MS).map { all -> all.mapTo(HashSet()) { it.pkg }.apply { if (selfTs() >= t - DAY_MS) add(context.packageName) } } }.distinctUntilChanged()
        val told = fresh.flatMapLatest { if (it.isEmpty()) flowOf(null) else parcel.updates(visits) }
        return combine(fresh, told, settings.data.map { it.updatesSeenMap }.distinctUntilChanged()) { pkgs, all, seen ->
            all?.firstOrNull { it.pkg in pkgs && (seen[it.pkg] ?: 0L) < it.at }?.let { Now.Fresh(it, catalog.find(it.pkg)) }
        }
    }

    /** When Augur itself was updated, 0 when it never was. */
    private fun selfTs(): Long = context.packageManager.getPackageInfo(context.packageName, 0).let { if (it.lastUpdateTime > it.firstInstallTime) it.lastUpdateTime else 0L }

    suspend fun seen(update: Updated) {
        val old = clock.millis() - DAY_MS
        settings.updateData { s ->
            val kept = s.updatesSeenMap.filterValues { it >= old }
            s.toBuilder().clearUpdatesSeen().putAllUpdatesSeen(kept + (update.pkg to update.at)).build()
        }
    }

    suspend fun answer(word: Vocab, knew: Boolean): Boolean {
        answer.value = Answer(word, Told.SAVING)
        val ok = fluency.answer(word.id, knew)
        if (ok) answeredTs.value = clock.millis()
        answer.value = Answer(word, if (!ok) Told.FAILED else if (knew) Told.KNEW else Told.AGAIN)
        return ok
    }

    fun play(game: Game): Intent = braine.intent(game.id)

    /** He is back on home: what he answered has been seen. */
    fun onShown() = answer.update { it?.takeIf { a -> a.told == Told.SAVING } }

    private fun day(t: Long): Long = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()
    private fun <T> Flow<T>.first(value: T): Flow<T> = onStart { emit(value) }.distinctUntilChanged()

    private companion object {
        /** A few words a day, and never one right after the other. */
        const val WORDS = 3
        const val HOUR_MS = 60 * 60 * 1000L
        const val DAY_MS = 24 * HOUR_MS
    }
}
