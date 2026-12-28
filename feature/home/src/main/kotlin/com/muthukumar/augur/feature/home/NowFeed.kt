package com.muthukumar.augur.feature.home

import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.Brain
import com.muthukumar.augur.core.context.EventIngestor
import com.muthukumar.augur.core.context.InstallWatcher
import com.muthukumar.augur.core.context.Moments
import com.muthukumar.augur.core.context.Music
import com.muthukumar.augur.core.context.MusicPlayer
import com.muthukumar.augur.core.context.NotificationStore
import com.muthukumar.augur.core.context.OngoingKind
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Predictor
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.settings.AugurSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/** Everything home could say at this moment, most pressing first, without what you swiped away. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class NowFeed @Inject constructor(
    private val notes: NotificationStore,
    private val installs: InstallWatcher,
    private val catalog: AppCatalog,
    private val log: LogDao,
    private val places: PlaceDao,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
    private val player: MusicPlayer,
    private val predictor: Predictor,
    private val moments: Moments,
    private val today: DayFeed,
    private val own: OwnFeed,
) {
    private val said = MutableStateFlow<String?>(null)
    private val away = MutableStateFlow<Set<Any>>(emptySet())
    /** Tasks swiped away, until they end: the next song or call shows again. */
    private val tasksAway = MutableStateFlow<Set<String>>(emptySet())

    /** The music swiped away, told by when it started: the next time it starts it shows again. */
    private val musicAway = MutableStateFlow<Long?>(null)
    /** Until when home doesn't offer music. */
    private val quietUntil = MutableStateFlow(0L)
    /** The app asked to play, until it does or can't. */
    private val asked = MutableStateFlow<String?>(null)

    /** [place] is where the phone is, as far as home knows; it starts when the suggested apps are first there. [visits] is when he came home, [brain] what Ascend says is left of today. */
    fun things(now: Flow<Long>, visits: Flow<Long>, permissions: Flow<PermissionState>, place: Flow<Long?>, brain: Flow<Brain?>): Flow<List<Now>> {
        val urgent = combine(said, permissions.map(Missing::of).distinctUntilChanged()) { text, missing -> listOfNotNull(text?.let(Now::Said), missing?.let(Now::Needs)) }
        val tasks = combine(notes.ongoing.onEach { up -> tasksAway.update { left -> left.intersect(up.map { it.key }.toSet()) } }, tasksAway) { up, left ->
            up.filter { it.ongoing != OngoingKind.MEDIA && it.key !in left }.map { Now.Ongoing(it, catalog.find(it.pkg)) }
        }
        val doing = combine(music(now), offer(now, place), tasks, settings.data.map { it.ongoingPillOff }.distinctUntilChanged()) { music, offer, tasks, off ->
            if (off) emptyList() else listOfNotNull(music ?: offer) + tasks
        }
        val apps = combine(installs.installing, installs.fresh(now)) { arriving, fresh -> arriving.map(Now::Arriving) to fresh.map(Now::New) }
        val questions = combine(log.gaps(), places.places(), settings.data, now) { gaps, places, s, t -> listOfNotNull(gap(gaps, s, t), place(places, s), settling(s, t)) }
        val habits = combine(usual(now), before(now), night(now), battery(now)) { app, back, night, power -> Known(listOfNotNull(app), listOfNotNull(back, night), listOfNotNull(power)) }
        val day = combine(today.things(now, visits, place), own.things(now, visits, today.nights.filterNotNull()).onStart { emit(Own()) }, over(now, brain), ::Triple)
        return combine(combine(urgent, habits, day, ::Triple), doing, apps, questions, away) { (first, known, his), busy, (arriving, fresh), last, gone ->
            val (day, own, over) = his
            // Closing the day tells about the alarm itself, and is alone while it plays.
            if (day.first.any { it is Now.Close && it.closing != null }) return@combine day.first
            val then = if (day.first.any { it is Now.Close || it is Now.Quiet }) known.then.filter { it !is Now.Night } else known.then
            // A word or a game comes after one task, or two of them would always keep it out of the list.
            (first + listOfNotNull(over) + day.first + known.first + arriving + busy + day.then.take(1) + own.then + day.then.drop(1) + then + fresh + own.last + known.last + last).filter { it.id !in gone }
        }
            .distinctUntilChanged()
    }

    /** The app that used up your head today, when one did. */
    private fun over(now: Flow<Long>, brain: Flow<Brain?>): Flow<Now?> = combine(now, brain) { t, b -> b?.past?.let { Now.Over(it, b.left, catalog.find(it.pkg), day(t)) } }

    /** What Augur alone knows about this moment, by how pressing it is. */
    private class Known(val first: List<Now>, val then: List<Now>, val last: List<Now>)

    private fun usual(now: Flow<Long>): Flow<Now?> =
        combine(moments.habit(now), now) { u, t -> u?.let { Now.Habit(it.app, it.scan, it.days, it.of, day(t)) } }.onStart { emit(null) }

    private fun before(now: Flow<Long>): Flow<Now?> = moments.back(now).map { b -> b?.let(Now::Before) }.onStart { emit(null) }

    /** The night is drawn from ten, when home starts to count down, to the alarm. */
    private fun night(now: Flow<Long>): Flow<Now?> = combine(moments.sleep(now), now) { s, t ->
        s?.takeIf { it.alarmTs > t }?.let {
            val at = Instant.ofEpochMilli(t).atZone(zone)
            val ten = at.toLocalDate().minusDays(if (at.hour < 12) 1 else 0).atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
            Now.Night(it.alarmTs, ((it.alarmTs - t) / MINUTE_MS).toInt(), ((it.alarmTs - t).toFloat() / (it.alarmTs - ten)).coerceIn(0f, 1f), time(ten, TIME), time(it.alarmTs, TIME))
        }
    }.onStart { emit(null) }

    /** To the nearest five minutes: Android's estimate isn't better than that. */
    private fun battery(now: Flow<Long>): Flow<Now?> = combine(moments.power(now), now) { p, t ->
        p?.let { Now.Battery(it, time((it.untilTs + FIVE_MS / 2) / FIVE_MS * FIVE_MS, TIME), day(t)) }
    }.onStart { emit(null) }

    private fun day(t: Long): Long = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()

    /** What plays, and for a while what stopped, to go back to. */
    private fun music(now: Flow<Long>): Flow<Now?> = combine(player.music, musicAway, now) { m, left, t ->
        m?.takeIf { it.startedTs != left && it.isFresh(t) }?.let { Now.Playing(it, catalog.find(it.pkg)) }
    }

    /** The music you usually play about now. */
    private fun offer(now: Flow<Long>, place: Flow<Long?>): Flow<Now?> {
        val usual = combine(now, place.distinctUntilChanged()) { t, here -> t to here }.mapLatest { (t, here) ->
            delay(AFTER_ROW_MS)
            t to predictor.usualMusic(here, catalog.players)
        }
        return combine<_, _, _, _, Now?>(usual, player.music, quietUntil, asked) { (t, usual), m, quiet, app ->
            usual?.takeIf { m?.playing != true && t >= quiet }?.let { catalog.find(it.pkg) }?.let { Now.Listen(it, usual, asked = app == it.pkg) }
        }.onStart { emit(null) } // the rest of the line doesn't wait for it
    }

    /** Has the music you usually play start. False when its app has to be opened for that. */
    suspend fun start(pkg: String): Boolean {
        asked.value = pkg
        return try { player.play(pkg) } finally { asked.value = null }
    }

    /** Something didn't work, said until the next return home. */
    fun say(text: String) { said.value = text }

    fun onShown() { said.value = null; today.onShown(); own.onShown() }

    suspend fun dismiss(now: Now) {
        when (now) {
            is Now.Said -> said.value = null
            is Now.Over -> away.update { it + now.id }
            is Now.Ongoing -> tasksAway.update { it + now.note.key }
            is Now.Playing -> musicAway.value = now.music.startedTs
            is Now.Listen -> quietUntil.value = clock.millis() + QUIET_MS
            is Now.Needs, is Now.Arriving, is Now.New, is Now.Before, is Now.Habit, is Now.Night, is Now.Battery,
            is Now.Do, is Now.Read, is Now.Word, is Now.Play, is Now.Quiet -> away.update { it + now.id }
            is Now.Fresh -> own.seen(now.update)
            is Now.Choose -> today.opened()
            is Now.Close -> today.leaveOpen(now.day)
            is Now.Gap -> settings.updateData { it.toBuilder().setDismissedGapTs(now.ts).build() }
            is Now.NamePlace -> answered(now.placeId)
            Now.Settling -> settings.updateData { it.toBuilder().setFirstRunDismissed(true).build() }
        }
    }

    suspend fun name(place: Now.NamePlace, name: String) {
        places.allPlaces().firstOrNull { it.id == place.placeId }?.let { places.updatePlace(it.copy(name = name)) }
        answered(place.placeId)
    }

    private suspend fun answered(placeId: Long) {
        settings.updateData { if (placeId in it.placePromptedList) it else it.toBuilder().addPlacePrompted(placeId).build() }
    }

    private fun place(places: List<Place>, s: AugurSettings): Now? =
        places.firstOrNull { it.name == null && it.visitCount >= PLACE_VISITS && it.id !in s.placePromptedList }?.let { Now.NamePlace(it.id, it.visitCount) }

    private fun settling(s: AugurSettings, now: Long): Now? =
        Now.Settling.takeIf { s.onboardedTs > 0 && !s.firstRunDismissed && now - s.onboardedTs < WEEK_MS }

    /**
     * The newest hole in the log that is a real one. A screen-on logged a moment after the first app
     * of a session, or in a later read, closes what looked like a hole.
     */
    private suspend fun gap(gaps: List<UsageEvent>, s: AugurSettings, now: Long): Now? {
        for (ts in gaps.map { it.ts }) {
            if (ts <= s.dismissedGapTs || now - ts > WEEK_MS) return null
            val end = log.firstEventAfter(ts) ?: continue
            if (!log.screenOnBetween(end, end + EventIngestor.GAP_SCREEN_WINDOW_MS)) return Now.Gap(ts, "${time(ts, DAY_TIME)}–${time(end, TIME)}")
        }
        return null
    }

    private fun time(ts: Long, format: DateTimeFormatter) = format.withZone(zone).format(Instant.ofEpochMilli(ts))

    private companion object {
        const val MINUTE_MS = 60_000L
        const val FIVE_MS = 5 * MINUTE_MS
        const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        const val PLACE_VISITS = 5
        /** The suggested apps are ranked on the way home; what you usually listen to is looked up after that. */
        const val AFTER_ROW_MS = 300L
        /** Music you swiped away isn't offered again before this. */
        const val QUIET_MS = 3 * 60 * 60 * 1000L
        val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE HH:mm")
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

/** Music that stopped stays on home this long, to go back to. */
private const val STOPPED_MS = 10 * 60 * 1000L

internal fun Music.isFresh(now: Long): Boolean = stoppedTs.let { it == null || now - it < STOPPED_MS }
