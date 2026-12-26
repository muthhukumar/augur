package com.muthukumar.augur.feature.home

import android.content.Intent
import android.provider.AlarmClock
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppScope
import com.muthukumar.augur.core.context.Atlas
import com.muthukumar.augur.core.context.NightMode
import com.muthukumar.augur.core.context.Northstar
import com.muthukumar.augur.core.context.Predictor
import com.muthukumar.augur.core.context.Reading
import com.muthukumar.augur.core.context.Tasks
import com.muthukumar.augur.core.context.Todo
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.settings.Later
import com.muthukumar.augur.engine.UsualNight
import com.muthukumar.augur.engine.minutesPast
import com.muthukumar.augur.engine.nextAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** What became of a task he touched on home. It stays there until he comes home again. */
sealed interface Mark {
    data object Saving : Mark
    data class Done(val at: String) : Mark
    /** It left, and [says] when it returns: "this evening". */
    data class Back(val says: String) : Mark
    data object Failed : Mark
}

/** When a task comes back: at [untilTs], at [placeId], on [leaving] it, or on [day], which Northstar itself remembers. */
data class BackWhen(val label: String, val says: String, val untilTs: Long = 0, val placeId: Long = 0, val leaving: Boolean = false, val day: LocalDate? = null)

/** Where closing the day has got to. A scene with a question waits for him. */
enum class Scene { MOVE, NOT_MOVED, ALARM, NO_ALARM, NOT_ALLOWED, QUIET, COLOURS, GOOD_NIGHT }

/**
 * The day being closed. [moved] and [quiet] are null until it is known, [alarm] when none is set. [offer] is the alarm
 * he usually needs, [sleep] how long he has until it rings, [until] when the night ends.
 */
data class Closing(
    val scene: Scene,
    val tasks: List<Todo>,
    val offer: String,
    val moved: Boolean? = null,
    val alarm: String? = null,
    val sleep: String? = null,
    val startMinute: Int = 0,
    val alarmMinute: Int = 0,
    val until: String = "",
    val quiet: Boolean? = null,
    /** The clock app was asked for the alarm and hasn't set it. */
    val alarmFailed: Boolean = false,
)

/** What his own day adds to home: [first] before the rest, [then] among it. */
class Day(val first: List<Now> = emptyList(), val then: List<Now> = emptyList())

/**
 * His day, from Northstar and Atlas: the tasks for now, choosing in the morning which one matters, what to read at
 * night, and closing the day. The hours are his own, learned from when he puts the phone away and takes it up again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class DayFeed @Inject constructor(
    private val northstar: Northstar,
    private val atlas: Atlas,
    private val night: NightMode,
    private val predictor: Predictor,
    private val catalog: AppCatalog,
    private val places: PlaceDao,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
    @param:AppScope private val scope: CoroutineScope,
) {
    private val marks = MutableStateFlow<Map<String, Pair<Todo, Mark>>>(emptyMap())
    private val closing = MutableStateFlow<Closing?>(null)
    /** His nights, once some are known; before that, [ANYBODY]'s. */
    private val usual = MutableStateFlow<UsualNight?>(null)
    /** His usual night, once it was looked up. */
    val nights: StateFlow<UsualNight?> = usual.asStateFlow()
    private var running: Job? = null
    /** How long the scenes last, of what they do; a test doesn't look at them. */
    internal var pace = 1f
    private var left: List<Todo> = emptyList()

    /** Where he is: [place] is null between places. */
    private class Here(val place: Long?)
    /** [here] is null until it is known where he is. */
    private class Held(val later: Map<String, Later>, val opened: Long, val closed: Long, val here: Here?, val places: List<Place>)
    private class Touched(val marks: Map<String, Pair<Todo, Mark>>, val closing: Closing?)

    /** [visits] is when he came home. */
    fun things(now: Flow<Long>, visits: Flow<Long>, place: Flow<Long?>): Flow<Day> {
        val hours = combine(now, visits.mapLatest { t ->
            delay(AFTER_ROW_MS) // the suggested apps are ranked first
            (predictor.night(t) ?: ANYBODY).also { usual.value = it }
        }) { t, u -> Hours.at(t, u, zone) }.distinctUntilChanged()
        val reading = hours.map { it.reading }.distinctUntilChanged().flatMapLatest { if (it) atlas.tonight(visits) else flowOf(null) }
        val held = combine(settings.data.map { Triple(it.laterMap, it.dayOpened, it.dayClosed) }.distinctUntilChanged(), place.distinctUntilChanged().map<Long?, Here?> { Here(it) }.onStart { emit(null) }, places.places()) { (later, opened, closed), here, all ->
            Held(later, opened, closed, here, all)
        }
        val told = combine(northstar.today(visits), reading, ::Pair)
        val touched = combine(marks, closing, ::Touched)
        return combine(combine(now, hours, ::Pair), told, held, night.until, touched) { (t, hours), (tasks, reading), held, until, touched ->
            day(t, hours, tasks, reading.orEmpty(), held, until, touched)
        }.onStart { emit(Day()) }
    }

    private fun day(t: Long, hours: Hours, tasks: Tasks?, reading: List<Reading>, held: Held, until: Long?, touched: Touched): Day {
        val home = catalog.find(Northstar.PKG)
        val today = date(t)
        val evening = date(t - HALF_DAY_MS)
        touched.closing?.let { return Day(listOf(Now.Close(home, 0, 0, null, evening.toEpochDay(), it))) }
        if (until != null && until > t) return Day(listOf(Now.Quiet(time(until), span(((until - t) / MINUTE_MS).toInt()), until)))

        val open = tasks?.left.orEmpty().filter { isHere(it, held, t) }
        val toMove = open.filter { task -> task.day?.let { it <= evening } == true }
        left = toMove
        val alarm = night.nextAlarm()?.takeIf { it in t..t + NIGHT_MS }?.let(::time)
        val close = Now.Close(home, tasks?.done ?: 0, toMove.size, alarm, evening.toEpochDay(), null).takeIf { hours.closing && held.closed < evening.toEpochDay() }
        val choice = tasks?.takeIf { hours.morning && it.star == null && open.size > 1 && held.opened < today.toEpochDay() }?.let { Now.Choose(open.take(CHOICES), home, today.toEpochDay()) }
        val read = reading.firstOrNull()?.takeIf { hours.reading }?.let { Now.Read(it, catalog.find(Atlas.PKG), evening.toEpochDay()) }

        val minute = minuteOf(t)
        val due = open.filter { it.minute != null && it.minute!! <= minute + SOON_MIN && (it.day ?: today) <= today }
        val rest = if (hours.closing) emptyList() else open.filter { it.minute == null && (!it.evening || minute >= tasks!!.eveningFrom) }
        val star = tasks?.star
        val turn = (due + rest).sortedByDescending { it.id == star } // stable: the rest stays in his order
        // A task he just finished has left Northstar's list; it stays here, saying so.
        val shown = touched.marks.values.map { it.first } + turn.filter { it.id !in touched.marks }
        val backs = backs(t, tasks?.eveningFrom, held)
        val doing = shown.take(touched.marks.size + TASKS).map { Now.Do(it, home, it.id == star, `when`(it, today), touched.marks[it.id]?.second, backs) }
        return Day(listOfNotNull(choice, close), listOfNotNull(read) + if (choice != null) emptyList() else doing)
    }

    /** Whether a task he wanted back later is back. What is due is forgotten. */
    private fun isHere(task: Todo, held: Held, t: Long): Boolean {
        val later = held.later[task.id] ?: return true
        val back = if (later.placeId == 0L) t >= later.untilTs else held.here != null && (held.here.place == later.placeId) != later.leaving
        if (back) scope.launch { settings.updateData { it.toBuilder().removeLater(task.id).build() } }
        return back
    }

    /** What he can answer to "give it back when", for where and when he is. */
    private fun backs(t: Long, eveningFrom: Int?, held: Held): List<BackWhen> = buildList {
        add(BackWhen("In an hour", "in an hour", untilTs = t + HOUR_MS))
        if (eveningFrom != null && minutesPast(eveningFrom, t, zone) in -HALF_DAY_MIN..-HOUR_MIN) add(BackWhen("This evening", "this evening", untilTs = nextAt(eveningFrom, t, zone)))
        val here = held.places.firstOrNull { it.id == held.here?.place && it.name != null }
        if (here != null && here.name != HOME) add(if (here.name == OFFICE) BackWhen("After work", "after work", placeId = here.id, leaving = true) else BackWhen("When I leave", "when you leave ${here.name}", placeId = here.id, leaving = true))
        held.places.firstOrNull { it.name == HOME && it.id != held.here?.place }?.let { add(BackWhen("When I’m home", "when you’re home", placeId = it.id)) }
        add(BackWhen("Tomorrow", "tomorrow", day = date(t).plusDays(1)))
    }

    /** Why it is here now, in a few words. */
    private fun `when`(task: Todo, today: LocalDate): String {
        val day = task.day
        val time = task.minute?.let { "%02d:%02d".format(it / 60, it % 60) }
        val said = when {
            day == null || day == today -> time?.let { "At $it" } ?: if (task.evening) "This evening" else "Today"
            day == today.minusDays(1) -> "From yesterday"
            day < today && day > today.minusDays(7) -> "From ${day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}"
            day < today -> "From ${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
            else -> "Due soon"
        }
        return listOf(said, task.place).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    // ---- what he does with a task

    private fun mark(task: Todo, mark: Mark?) = marks.update { if (mark == null) it - task.id else it + (task.id to (task to mark)) }

    suspend fun finish(task: Todo): Boolean {
        mark(task, Mark.Saving)
        return northstar.finish(task.id).also { mark(task, if (it) Mark.Done(time(clock.millis())) else Mark.Failed) }
    }

    suspend fun back(task: Todo, at: BackWhen): Boolean {
        val ok = at.day?.let { day -> mark(task, Mark.Saving); northstar.move(listOf(task.id), day) } ?: run {
            settings.updateData { it.toBuilder().putLater(task.id, Later.newBuilder().setUntilTs(at.untilTs).setPlaceId(at.placeId).setLeaving(at.leaving).build()).build() }
            true
        }
        mark(task, if (ok) Mark.Back(at.says) else Mark.Failed)
        return ok
    }

    /** Takes back what he did last with it. */
    suspend fun undo(task: Todo, mark: Mark?): Boolean {
        val ok = when {
            mark is Mark.Done -> northstar.reopen(task.id)
            settings.data.first().containsLater(task.id) -> { settings.updateData { it.toBuilder().removeLater(task.id).build() }; true }
            mark is Mark.Back -> northstar.move(listOf(task.id), task.day ?: date(clock.millis()))
            else -> true
        }
        if (ok) mark(task, null)
        return ok
    }

    /** This one matters most today: it leads until he has done it. */
    suspend fun choose(task: Todo): Boolean = northstar.star(task.id).also { if (it) opened() }
    suspend fun opened() { settings.updateData { it.toBuilder().setDayOpened(date(clock.millis()).toEpochDay()).build() } }

    // ---- closing the day

    /** Moves what is left to the day he wakes up to. Then the alarm, and then quiet. */
    fun close() {
        if (closing.value != null) return
        scope.launch { closed(date(clock.millis() - HALF_DAY_MS).toEpochDay()) }
        closing.value = Closing(Scene.MOVE, left, "%02d:%02d".format(offer() / 60, offer() % 60), startMinute = minuteOf(clock.millis()))
        move()
    }

    fun move() = go {
        val tasks = closing.value?.tasks.orEmpty()
        if (tasks.isNotEmpty()) {
            closing.update { it?.copy(scene = Scene.MOVE, moved = null) }
            val saved = async { northstar.move(tasks.map { it.id }, date((usual.value ?: ANYBODY).wakeAfter(clock.millis(), zone))) }
            pause(BEFORE_MS)
            val ok = saved.await()
            closing.update { it?.copy(moved = ok, scene = if (ok) Scene.MOVE else Scene.NOT_MOVED) }
            if (!ok) return@go
            pause(AFTER_MS)
        }
        alarm()
    }

    /** Leaves the tasks where they are and goes on. */
    fun leaveTasks() = go { alarm() }

    /** Has the clock app set his usual alarm; [start] opens it. Goes on once the alarm is really there. */
    fun setAlarm(start: (Intent) -> Boolean) = go {
        val at = offer()
        val asked = start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, at / 60).putExtra(AlarmClock.EXTRA_MINUTES, at % 60).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        var tries = if (asked) ALARM_TRIES else 0
        while (tries-- > 0 && tonightsAlarm() == null) delay(ALARM_WAIT_MS)
        if (tonightsAlarm() == null) closing.update { it?.copy(alarmFailed = true) } else alarm()
    }

    fun noAlarm() = go { quiet() }
    fun stayLoud() = go { closing.update { it?.copy(scene = Scene.GOOD_NIGHT, quiet = false) } }

    private fun go(work: suspend CoroutineScope.() -> Unit) { running?.cancel(); running = scope.launch(block = work) }

    private suspend fun pause(ms: Long) = delay((ms * pace).toLong())

    private fun tonightsAlarm(): Long? = night.nextAlarm()?.takeIf { it - clock.millis() in 0..NIGHT_MS }

    private suspend fun alarm() {
        val at = tonightsAlarm()
        if (at == null) { closing.update { it?.copy(scene = Scene.NO_ALARM, alarm = null) }; return }
        val now = clock.millis()
        closing.update { it?.copy(scene = Scene.ALARM, alarm = time(at), alarmMinute = minuteOf(at), sleep = span(((at - now) / MINUTE_MS).toInt())) }
        pause(SCENE_MS)
        quiet()
    }

    private suspend fun quiet() {
        if (!night.allowed()) { closing.update { it?.copy(scene = Scene.NOT_ALLOWED) }; return }
        val until = tonightsAlarm() ?: (usual.value ?: ANYBODY).wakeAfter(clock.millis(), zone)
        val ok = night.begin(until)
        closing.update { it?.copy(scene = if (ok) Scene.QUIET else Scene.GOOD_NIGHT, quiet = ok, until = time(until)) }
        if (!ok) return
        pause(SCENE_MS)
        closing.update { it?.copy(scene = Scene.COLOURS) }
        pause(SCENE_MS)
        closing.update { it?.copy(scene = Scene.GOOD_NIGHT) }
    }

    /** He is back on home: what was finished has been seen, and what waited for an answer in Settings goes on. */
    fun onShown() {
        marks.update { all -> all.filterValues { it.second is Mark.Saving } }
        when (closing.value?.scene) {
            Scene.GOOD_NIGHT -> closing.value = null
            Scene.NOT_ALLOWED -> if (night.allowed()) go { quiet() }
            Scene.NO_ALARM -> if (tonightsAlarm() != null) go { alarm() }
            else -> Unit
        }
        scope.launch { night.check() }
    }

    /** Colour and sound come back before the alarm. */
    suspend fun wake() = night.end()

    /** Swiped away. What closing the day has already done stays done. */
    suspend fun leaveOpen(evening: Long) {
        running?.cancel()
        closing.value = null
        closed(evening)
    }

    private suspend fun closed(evening: Long) { settings.updateData { it.toBuilder().setDayClosed(evening).build() } }

    /** His usual time to get up, to the quarter before it. */
    private fun offer(): Int = (usual.value ?: ANYBODY).wake / QUARTER * QUARTER

    private fun date(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
    private fun minuteOf(t: Long): Int = Instant.ofEpochMilli(t).atZone(zone).let { it.hour * 60 + it.minute }
    private fun time(t: Long): String = TIME.withZone(zone).format(Instant.ofEpochMilli(t))

    private companion object {
        const val HOME = "Home"
        const val OFFICE = "Office"
        /** Until five of his nights are known. */
        val ANYBODY = UsualNight(bed = 23 * 60, wake = 7 * 60)
        const val MINUTE_MS = 60_000L
        const val HOUR_MIN = 60
        const val HOUR_MS = 60 * MINUTE_MS
        const val HALF_DAY_MIN = 12 * 60
        const val HALF_DAY_MS = 12 * HOUR_MS
        /** An alarm further away than this isn't for tonight. */
        const val NIGHT_MS = 14 * HOUR_MS
        const val QUARTER = 15
        const val TASKS = 2
        const val CHOICES = 4
        /** A task with a time shows this long before it. */
        const val SOON_MIN = 60
        const val AFTER_ROW_MS = 300L
        /** How long a scene is there to be read; the work itself is quicker. */
        const val SCENE_MS = 1700L
        const val BEFORE_MS = 700L
        const val AFTER_MS = 1200L
        const val ALARM_TRIES = 20
        const val ALARM_WAIT_MS = 200L
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

/** What part of his own day it is. */
internal data class Hours(val morning: Boolean, val evening: Boolean, val reading: Boolean, val closing: Boolean) {
    companion object {
        private const val DAY = 24 * 60
        /** Before he usually puts the phone away: time to close the day, and to read. */
        private const val CLOSE_BEFORE = 60
        private const val READ_BEFORE = 150
        /** The morning starts before he usually gets up, and lasts until the question no longer helps. */
        private const val EARLY = 120
        private const val MORNING = 7 * 60
        /** The evening starts this long after he gets up, and lasts until it is time to close the day. */
        private const val WAKING = 11 * 60

        fun at(t: Long, usual: UsualNight, zone: ZoneId): Hours {
            fun since(minute: Int) = Math.floorMod(minutesPast(minute, t, zone), DAY)
            val length = Math.floorMod(usual.wake - usual.bed, DAY) - EARLY
            val evening = usual.wake + WAKING
            return Hours(
                morning = since(usual.wake - EARLY) < MORNING,
                evening = since(evening) < Math.floorMod(usual.bed - CLOSE_BEFORE - evening, DAY),
                reading = since(usual.bed - READ_BEFORE) < READ_BEFORE + length,
                closing = since(usual.bed - CLOSE_BEFORE) < CLOSE_BEFORE + length,
            )
        }
    }
}
