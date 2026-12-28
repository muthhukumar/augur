package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect as PixelRect
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.AppLauncher
import com.muthukumar.augur.core.context.Ascend
import com.muthukumar.augur.core.context.Atlas
import com.muthukumar.augur.core.context.Brain
import com.muthukumar.augur.core.context.Calls
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.ContactBook
import com.muthukumar.augur.core.context.Corrections
import com.muthukumar.augur.core.context.DockSlots
import com.muthukumar.augur.core.context.DockStore
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.context.HomeSession
import com.muthukumar.augur.core.context.InstallWatcher
import com.muthukumar.augur.core.context.Limit
import com.muthukumar.augur.core.context.Limits
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.LongBreak
import com.muthukumar.augur.core.context.Moments
import com.muthukumar.augur.core.context.Music
import com.muthukumar.augur.core.context.MusicPlayer
import com.muthukumar.augur.core.context.Northstar
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.NotificationStore
import com.muthukumar.augur.core.context.OngoingKind
import com.muthukumar.augur.core.context.PeopleSource
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.context.Person
import com.muthukumar.augur.core.context.RowController
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ScreenLock
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileController
import com.muthukumar.augur.core.context.TileOutcome
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.context.TileSuggestion
import com.muthukumar.augur.core.context.ToCall
import com.muthukumar.augur.core.context.Todo
import com.muthukumar.augur.core.context.Waiter
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeLayouts
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.TileSource
import com.muthukumar.augur.core.data.settings.TileSettings
import com.muthukumar.augur.feature.search.Asked
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What covers home. The Home button closes it. */
sealed interface Cover {
    data object None : Cover
    data object Search : Cover
    data object Widgets : Cover
    /** Choosing the app for an empty dock slot. */
    data class DockApp(val slot: Int) : Cover
    /** Choosing the people he calls. */
    data object People : Cover
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val catalog: AppCatalog,
    private val launcher: AppLauncher,
    private val session: HomeSession,
    private val permissionsReader: Permissions,
    private val homeDao: HomeDao,
    private val log: LogDao,
    private val settings: SettingsStore,
    private val rows: RowController,
    private val corrections: Corrections,
    private val dockStore: DockStore,
    private val screenLock: ScreenLock,
    private val people: PeopleSource,
    private val contactBook: ContactBook,
    private val notes: NotificationStore,
    private val installs: InstallWatcher,
    private val feed: NowFeed,
    private val player: MusicPlayer,
    private val limitsStore: Limits,
    private val moments: Moments,
    private val longBreak: LongBreak,
    val day: DayFeed,
    val own: OwnFeed,
    val northstar: Northstar,
    val atlas: Atlas,
    ascend: Ascend,
    private val box: OneBox,
    val calls: Calls,
    val tiles: TileController,
    val widgets: HomeWidgets,
    val widgetHost: WidgetHost,
    private val clock: Clock,
    val zone: ZoneId,
) : ViewModel() {

    val apps: StateFlow<List<AppEntry>> = catalog.apps

    /** The suggested apps and everything ranked with them. Changes only on return home, and once more right after. */
    val row: StateFlow<LiveRow?> = rows.row

    private val permissions = MutableStateFlow(permissionsReader.read())

    private val _now = MutableStateFlow(clock.millis())
    /** Ticks on every return home, and each minute while home is up. */
    val now: StateFlow<Long> = _now.asStateFlow()

    /** When he last came home: the people he calls change with it, not while he looks at them. */
    private val cameHome = MutableStateFlow(clock.millis())
    private val _visit = MutableStateFlow(0)
    /** Counts returns home. */
    val visit: StateFlow<Int> = _visit.asStateFlow()

    /** What gives home its shape and hasn't been read yet. */
    private val unread = MutableStateFlow(Shape.entries.toSet())
    private enum class Shape { LAYOUT, DOCK, PEOPLE }
    private fun <T> Flow<T>.shapes(part: Shape): Flow<T> = onEach { unread.update { it - part } }

    /** Home shows once its shape is known, so it never builds up in front of him. What takes too long comes when it does. */
    val ready: StateFlow<Boolean> = flow {
        withTimeoutOrNull(READY_MS) { unread.first { it.isEmpty() } }
        emit(true)
    }.kept(false)

    val layout: StateFlow<HomeLayout> = flow {
        // Augur itself starts anew: so does home.
        settings.updateData { s -> HomeLayouts.of(s).let { if (it.startsAway && !it.putAway) HomeLayouts.write(s, it.copy(putAway = true)) else s } }
        emitAll(settings.data.map(HomeLayouts::of))
    }.shapes(Shape.LAYOUT).kept(HomeLayout.DEFAULT)
    val tileSettings: StateFlow<TileSettings> = settings.data.map { it.tiles }.kept(TileSettings.getDefaultInstance())

    val dock: StateFlow<List<AppEntry?>> = combine(catalog.apps, homeDao.appMeta(), layout) { apps, meta, l ->
        val byPkg = apps.associateBy { it.pkg }
        apps.isNotEmpty() to dockStore.slots(meta, l.dockSlots).map { byPkg[it] }
    }.filter { (loaded, _) -> loaded }.map { it.second }.shapes(Shape.DOCK).kept(emptyList())

    val waiting: StateFlow<Map<String, List<Note>>> = notes.waiting
    val tileStates: StateFlow<Map<Tile, TileState>> = tiles.states
    /** The apps he set a daily limit for, with today's opens. */
    val limits: StateFlow<Map<String, Limit>> = limitsStore.today(_now).kept(emptyMap())
    /** Who is waiting for an answer. */
    val waiters: StateFlow<List<Waiter>> = moments.waiters.kept(emptyList())
    /** The people he calls, who to call now first. */
    val callers: StateFlow<List<ToCall>> = calls.people(cameHome).shapes(Shape.PEOPLE).kept(emptyList())
    val chosenCallers: StateFlow<List<String>> = calls.chosen.kept(emptyList())
    /** How much head you have left today, from Ascend; null keeps home as it is without it. */
    val brain: StateFlow<Brain?> = ascend.brain(_now).kept(null)
    val things: StateFlow<List<Now>> = feed.things(_now, cameHome, permissions, rows.row.filterNotNull().map { it.snapshot.placeId }, brain).kept(emptyList())

    private val _cover = MutableStateFlow<Cover>(Cover.None)
    val cover: StateFlow<Cover> = _cover.asStateFlow()

    private val _held = MutableStateFlow<Held?>(null)
    /** What is being held: its card or menu is open. */
    val held: StateFlow<Held?> = _held.asStateFlow()

    private val _refused = MutableStateFlow<String?>(null)
    /** The widget Android wouldn't let Augur add; the picker says so under it. */
    val refused: StateFlow<String?> = _refused.asStateFlow()

    init {
        // The action in search says what plays too.
        viewModelScope.launch { player.music.map { it?.playing to it?.playback?.title }.distinctUntilChanged().collect { tiles.refresh() } }
    }

    private fun <T> Flow<T>.kept(first: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.Eagerly, first)

    // ---------------------------------------------------------------- coming and going

    private var resumedAt = 0L

    fun onResume() {
        starting = null
        resumedAt = clock.millis()
        _visit.value++
        rows.onShown() // first: what else happens on coming home reads the same log and would keep it waiting
        _now.value = resumedAt
        cameHome.value = resumedAt
        permissions.value = permissionsReader.read()
        contactsAnswered()
        feed.onShown()
        widgets.onShown()
        installs.start()
        viewModelScope.launch { runCatching { screenLock.tidy(); tiles.refresh() } }
    }

    /** The first frame is up: the log is read now, so it doesn't compete with that frame for the CPU. */
    fun firstFrameDrawn() = session.onHomeShown(canIngest = permissions.value.usageAccess, shownAt = resumedAt)

    /** Home left the screen: an app opened, or the screen turned off. */
    fun onStop() {
        _held.value = null
        widgets.onHidden()
        rows.onHidden()
    }

    /** From the first touch on, the suggested apps stay as they are. */
    fun onTouch() = rows.onTouch()

    fun tick() { _now.value = clock.millis() }

    /** He comes back to the phone after leaving it alone for longer than [breakAfter]. */
    val longBreaks: Flow<Unit> = longBreak.over
    val breakAfter: StateFlow<Long> = longBreak.after

    fun homePressed() { _held.value = null; _cover.value = Cover.None }

    fun show(c: Cover) {
        _refused.value = null
        _held.value = null
        _cover.value = c
    }

    fun hold(h: Held?) { _held.value = h }

    fun say(text: String) = feed.say(text)

    // ---------------------------------------------------------------- opening things

    /** What was started last and when, until home is next up. */
    private var starting: Pair<String, Long>? = null

    /** The second tap of a double tap lands before the app does and must not start it again. */
    private fun alreadyStarting(key: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (starting?.let { it.first == key && now - it.second < DOUBLE_TAP_MS } == true) return true
        starting = key to now
        return false
    }

    /** False when it couldn't start; home then says why. */
    suspend fun open(app: AppEntry, source: LaunchSource, slot: Int? = null, bounds: PixelRect? = null, opts: Bundle? = null): Boolean {
        if (alreadyStarting(app.key)) return true
        widgets.onLaunch()
        return launcher.launch(app, source, slot, bounds, opts).also { if (!it) say("${app.label} couldn't be opened") }
    }

    suspend fun open(s: ShortcutEntry, source: LaunchSource, slot: Int? = null, bounds: PixelRect? = null, opts: Bundle? = null): Boolean {
        if (alreadyStarting(s.key)) return true
        widgets.onLaunch()
        return launcher.launch(s, source, slot, bounds, opts).also { if (!it) say("${s.label} isn't offered by ${s.appLabel} anymore") }
    }

    suspend fun open(e: RowEntry, bounds: PixelRect?, opts: Bundle?): Boolean {
        rows.launched(e.key, e.slot)
        return e.shortcut?.let { open(it, LaunchSource.PREDICTION_ROW, e.slot, bounds, opts) } ?: open(e.app, LaunchSource.PREDICTION_ROW, e.slot, bounds, opts)
    }

    suspend fun open(note: Note): Boolean {
        widgets.onLaunch()
        return notes.open(note).also { if (!it) say("That notification doesn't open anything") }
    }

    // ---------------------------------------------------------------- the music

    /** Pauses the music or goes on. When its player has closed, it is asked to start again. */
    suspend fun playPause(m: Music): Boolean = player.toggle() || play(m.pkg)
    /** Has [pkg] play, or opens it when it doesn't. */
    suspend fun play(pkg: String): Boolean = feed.start(pkg) || openPlayer(pkg)
    fun skip(ahead: Boolean) = if (ahead) player.next() else player.previous()
    fun seekTo(ms: Long) = player.seekTo(ms)

    /** What plays, in its own app: where its notification leads, or the app. */
    suspend fun openPlayer(pkg: String): Boolean {
        notes.ongoing.value.firstOrNull { it.pkg == pkg && it.ongoing == OngoingKind.MEDIA }?.let { return open(it) }
        return catalog.find(pkg)?.let { open(it, LaunchSource.ONGOING) } == true
    }

    /**
     * Runs [tile]. [start] opens a screen and says whether it could; what the tile still needs to know
     * is asked at [at]. False when nothing was done.
     */
    suspend fun use(tile: Tile, source: TileSource, at: Rect?, start: (Intent) -> Boolean): Boolean {
        return when (val out = tiles.use(tile, source)) {
            TileOutcome.Done -> true
            is TileOutcome.Start -> start(out.intent).also { if (!it) say("No app on this phone does that") }
            is TileOutcome.Sheet -> { _held.value = Held.Ask(out.tile, at); true }
            is TileOutcome.Grant -> { start(out.intent); false }
            is TileOutcome.Failed -> { say(out.message); false }
        }
    }

    /** Double-tap on the wallpaper. */
    fun lock() {
        if (tileSettings.value.doubleTapOff) return
        viewModelScope.launch {
            if (screenLock.ready(screenLock.method())) tiles.use(Tile.LOCK, TileSource.DOUBLE_TAP)
            else say("To lock with a double tap, choose how in Settings")
        }
    }

    // ---------------------------------------------------------------- what a held app says and does

    suspend fun facts(app: AppEntry, entry: RowEntry?): AppFacts = withContext(Dispatchers.Default) {
        AppFacts(
            days = limitsStore.days(app.pkg, clock.millis()),
            actions = catalog.actionsOf(app).filter { it.candKey != entry?.key },
            canUninstall = catalog.canUninstall(app),
        )
    }

    fun limit(app: AppEntry, most: Int?) { viewModelScope.launch { limitsStore.set(app.pkg, most) } }

    fun notNow(e: RowEntry) = correct(e.key) { corrections.notNow(e.key, it.snapshot) }
    fun neverHere(e: RowEntry) = correct(e.key) { corrections.neverHere(e.key, it.snapshot) }
    fun notNow(s: TileSuggestion) = correct(s.key) { corrections.notNow(s.key, it.snapshot) }

    /** Its place empties now; the rest waits for the next return home. */
    private fun correct(key: String, write: suspend (LiveRow) -> Unit) {
        _held.value = null
        val r = rows.latest() ?: return
        rows.clear(key)
        viewModelScope.launch { write(r) }
    }

    fun neverSuggest(tile: Tile) {
        _held.value = null
        rows.clear(tile.key)
        viewModelScope.launch {
            settings.updateData { s -> if (tile.id in s.tiles.hiddenList) s else s.toBuilder().setTiles(s.tiles.toBuilder().addHidden(tile.id)).build() }
        }
    }

    fun openInfo(app: AppEntry) {
        _held.value = null
        runCatching { catalog.openAppInfo(app, null) }.onFailure { say("Android couldn't show ${app.label}'s page") }
    }

    // ---------------------------------------------------------------- the dock

    /** [app] gets a place in the dock: the first free one, or one more. */
    fun keepInDock(app: AppEntry) {
        _held.value = null
        val l = layout.value.let { if (it.isHidden(HomeZone.DOCK)) it.withHidden(HomeZone.DOCK, false) else it }
        viewModelScope.launch {
            val slots = dockStore.slots(homeDao.appMetaList(), l.dockSlots)
            val free = slots.indexOf(null).takeIf { it >= 0 } ?: l.dockSlots
            if (free == HomeLayout.MAX_DOCK) { say("The dock is full. Drag ${app.label} onto the app it should replace"); return@launch }
            change(l.copy(dockSlots = maxOf(l.dockSlots, free + 1)))
            putInDock(app, free)
        }
    }

    fun chooseForDock(app: AppEntry, slot: Int) {
        _cover.value = Cover.None
        viewModelScope.launch { putInDock(app, slot) }
    }

    fun takeOutOfDock(app: AppEntry) {
        _held.value = null
        viewModelScope.launch { dockStore.update { dock -> dock.map { p -> p.takeIf { it != app.pkg } } } }
    }

    /** What was carried landed on dock slot [slot]. */
    fun land(c: Carried, slot: Int) {
        viewModelScope.launch { if (c.slot != null) dockStore.update { DockSlots.move(it, c.slot, slot) } else putInDock(c.app, slot) }
    }

    /** An app from the row leaves it: what is in the dock isn't suggested. */
    private suspend fun putInDock(app: AppEntry, slot: Int) {
        rows.latest()?.let { corrections.pin(app.pkg, it.snapshot) }
        dockStore.update { DockSlots.put(it, app.pkg, slot, maxOf(layout.value.dockSlots, slot + 1)) }
        rows.clear(app.pkg)
    }

    // ---------------------------------------------------------------- the people he calls

    fun chooseCaller(key: String) { viewModelScope.launch { calls.choose(key) } }
    fun dropCaller(key: String) { viewModelScope.launch { calls.drop(key) } }
    fun callIntent(f: Friend): Intent = calls.intent(f)
    suspend fun photo(f: Friend, px: Int): Bitmap? = calls.photo(f, px)

    // ---------------------------------------------------------------- how home is laid out

    fun putAway(away: Boolean) { viewModelScope.launch { settings.updateData { HomeLayouts.write(it, HomeLayouts.of(it).copy(putAway = away)) } } }

    fun change(l: HomeLayout) { viewModelScope.launch { settings.updateData { HomeLayouts.write(it, l) } } }

    fun suggestActions(on: Boolean) {
        viewModelScope.launch { settings.updateData { it.toBuilder().setTiles(it.tiles.toBuilder().setStripOff(!on)).build() } }
    }

    fun setCapture(pkg: String) { viewModelScope.launch { tiles.setCapture(pkg) } }

    fun added(id: Int, info: AppWidgetProviderInfo) {
        widgets.add(id, info)
        _cover.value = Cover.None
    }

    fun refused(info: AppWidgetProviderInfo) { _refused.value = info.provider.flattenToString() }

    // ---------------------------------------------------------------- the now line

    fun dismiss(now: Now) { viewModelScope.launch { feed.dismiss(now) } }
    /** In the view model: it is saved even when the card has gone. */
    suspend fun choose(task: Todo): Boolean = viewModelScope.async { day.choose(task) }.await()
    fun name(place: Now.NamePlace, name: String) { viewModelScope.launch { feed.name(place, name) } }

    // ---------------------------------------------------------------- search

    /** Asks his own apps for [query]. */
    fun ask(query: String): Flow<List<Asked>> = box.ask(query)
    suspend fun wakeApps() = box.wake()

    fun likelihood(key: String): Double = rows.latest()?.p?.get(key) ?: 0.0

    suspend fun shortcuts(): List<ShortcutEntry> = catalog.shortcuts()

    /** When each app was last opened; for one never opened, when it could first have been: since its install, or since the log began. */
    suspend fun lastOpened(): Map<String, Long> {
        val opened = log.lastOpens().associate { it.pkg to it.ts }
        val start = log.firstLaunchTs() ?: return emptyMap()
        return apps.value.associate { it.pkg to (opened[it.pkg] ?: maxOf(it.installedTs, start)) }
    }

    /** Up to 4 people used in the last 14 days: the likely ones first, then who wrote last. */
    suspend fun recentPeople(): List<ShortcutEntry> = runCatching {
        val heard = people.lastHeard()
        people.recent(people.all(), heard = heard).sortedWith(
            compareByDescending<Person> { likelihood(it.key) }.thenByDescending { heard[it.sender] ?: 0L }.thenByDescending { it.shortcut.changedTs },
        ).take(PEOPLE).map { it.shortcut }
    }.getOrDefault(emptyList())

    private val _contactsAllowed = MutableStateFlow(contactBook.allowed())
    val contactsAllowed: StateFlow<Boolean> = _contactsAllowed.asStateFlow()
    private val _callsAllowed = MutableStateFlow(calls.allowed())
    val callsAllowed: StateFlow<Boolean> = _callsAllowed.asStateFlow()
    fun contactsAnswered() {
        _contactsAllowed.value = contactBook.allowed()
        _callsAllowed.value = calls.allowed()
        cameHome.value = clock.millis() // the people he calls can be read now
    }
    suspend fun contacts(): List<Contact> = contactBook.all()
    suspend fun photo(c: Contact): Bitmap? = contactBook.photo(c)

    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)
    suspend fun sign(app: AppEntry, px: Int): Bitmap? = catalog.sign(app, px)
    suspend fun face(w: Waiter, px: Int): Bitmap? = moments.face(w, px)
    suspend fun icon(s: ShortcutEntry, px: Int): Bitmap? = catalog.shortcutIcon(s, px)

    private companion object {
        const val DOUBLE_TAP_MS = 800L
        const val READY_MS = 700L
        const val PEOPLE = 4
    }
}
