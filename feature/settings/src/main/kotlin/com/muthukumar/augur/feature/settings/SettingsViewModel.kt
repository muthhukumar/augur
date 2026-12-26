package com.muthukumar.augur.feature.settings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.CaptureTarget
import com.muthukumar.augur.core.context.ContextSampler
import com.muthukumar.augur.core.context.EventIngestor
import com.muthukumar.augur.core.context.LearnStep
import com.muthukumar.augur.core.context.LearnedSource
import com.muthukumar.augur.core.context.LearningEraser
import com.muthukumar.augur.core.context.LockMethod
import com.muthukumar.augur.core.context.LogRetention
import com.muthukumar.augur.core.context.MotionTracker
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.context.PlaceRepository
import com.muthukumar.augur.core.context.ScreenLock
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileController
import com.muthukumar.augur.core.context.WeeklyLearning
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.DatabaseExporter
import com.muthukumar.augur.core.data.EvalDao
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.LearnDao
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.MaintenanceDao
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.settings.TileSettings
import com.muthukumar.augur.core.data.settings.WallpaperSettings
import com.muthukumar.augur.core.data.stickiness
import com.muthukumar.augur.core.design.HomeTextChoice
import com.muthukumar.augur.engine.RhythmStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** What a piece of work has to say when it is done. */
sealed interface Told {
    data class Note(val title: String, val detail: String? = null, val undo: (() -> Unit)? = null) : Told
    data class Share(val file: File) : Told
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    private val catalog: AppCatalog,
    private val homeDao: HomeDao,
    private val placeDao: PlaceDao,
    private val log: LogDao,
    private val maintenance: MaintenanceDao,
    evalDao: EvalDao,
    private val learnDao: LearnDao,
    private val learnedSource: LearnedSource,
    private val weekly: WeeklyLearning,
    private val tiles: TileController,
    private val screenLock: ScreenLock,
    private val permissionsReader: Permissions,
    private val motionTracker: MotionTracker,
    private val wallpapers: Wallpapers,
    private val exporter: DatabaseExporter,
    private val retention: LogRetention,
    private val eraser: LearningEraser,
    private val ingestor: EventIngestor,
    private val placeRepository: PlaceRepository,
    private val sampler: ContextSampler,
    private val clock: Clock,
    val zone: ZoneId,
) : ViewModel() {

    private val results = Channel<Told>(Channel.BUFFERED)
    val told: Flow<Told> = results.receiveAsFlow()
    private fun tell(title: String, detail: String? = null, undo: (() -> Unit)? = null) { results.trySend(Told.Note(title, detail, undo)) }

    private fun <T> Flow<T>.shown(first: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), first)

    val apps: StateFlow<List<AppEntry>> = catalog.apps
    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)

    /** Reads again what changes outside Settings. Called each time Settings comes to the front. */
    fun refresh() {
        refreshPermissions()
        refreshWallpaper()
        refreshKept()
        refreshLearned()
        here.value = sampler.place()
        viewModelScope.launch { _captureTargets.value = withContext(Dispatchers.IO) { tiles.captureTargets() } }
    }

    // ---------------------------------------------------------------- home

    private val lockReady = MutableStateFlow(emptySet<LockMethod>())
    private fun readLock() { lockReady.value = LockMethod.entries.filterTo(HashSet(), screenLock::ready) }

    val home: StateFlow<HomeChoices?> = combine(settings.data, lockReady, catalog.apps) { s, ready, apps ->
        val method = LockMethod.of(s.tiles.lockMethod)
        HomeChoices(
            quickActions = !s.tiles.stripOff,
            hidden = s.tiles.hiddenList.mapNotNull(Tile::of),
            capture = s.tiles.capturePkg.ifEmpty { null }?.let { pkg -> CaptureTarget(pkg, apps.firstOrNull { it.pkg == pkg }?.label ?: pkg) },
            goingOn = !s.ongoingPillOff,
            doubleTap = !s.tiles.doubleTapOff,
            lock = LockState(method, method in ready, screenLock.onDemand),
        )
    }.shown(null)

    private val _captureTargets = MutableStateFlow<List<CaptureTarget>>(emptyList())
    val captureTargets: StateFlow<List<CaptureTarget>> = _captureTargets.asStateFlow()

    private fun updateTiles(change: TileSettings.Builder.() -> Unit) {
        viewModelScope.launch { settings.updateData { it.toBuilder().setTiles(it.tiles.toBuilder().apply(change)).build() } }
    }

    fun setQuickActions(on: Boolean) = updateTiles { stripOff = !on }
    fun setDoubleTap(on: Boolean) = updateTiles { doubleTapOff = !on }

    fun bringBack(tile: Tile) {
        updateTiles { val others = hiddenList.filter { it != tile.id }; clearHidden(); addAllHidden(others) }
        tell("${tile.label} is back") { updateTiles { if (tile.id !in hiddenList) addHidden(tile.id) } }
    }

    fun setCapture(pkg: String?) { viewModelScope.launch { tiles.setCapture(pkg) } }

    fun setGoingOn(on: Boolean) { viewModelScope.launch { settings.updateData { it.toBuilder().setOngoingPillOff(!on).build() } } }

    fun setLockMethod(method: LockMethod) { viewModelScope.launch { screenLock.use(method); readLock() } }

    /** The system screen that turns the chosen way to lock on. */
    fun lockIntent(): Intent = screenLock.grantIntent(home.value?.lock?.method ?: LockMethod.ACCESSIBILITY)

    // ---------------------------------------------------------------- what it learned

    private val _learned = MutableStateFlow(LearnedRead())
    val learned: StateFlow<LearnedRead> = _learned.asStateFlow()
    private var reading: Job? = null

    fun refreshLearned() {
        reading?.cancel()
        reading = viewModelScope.launch {
            val read = runCatching { learnedSource.load() }
            read.exceptionOrNull()?.let { if (it is CancellationException) throw it; Log.w(TAG, "can't read what was learned", it) }
            _learned.update { old -> LearnedRead(read.getOrNull() ?: old.learned, read.exceptionOrNull()?.why()) }
        }
    }

    internal val check: StateFlow<CheckWords?> = combine(settings.data, evalDao.latestRun(), learnDao.latestModelInfo()) { s, run, model ->
        checkWords(s.ranker, run, model, clock.millis(), zone)
    }.shown(null)

    val steadiness: StateFlow<Double?> = settings.data.map { it.stickiness() }.shown(null)
    fun setSteadiness(value: Double) { viewModelScope.launch { settings.updateData { it.toBuilder().setRowStickiness(value).build() } } }

    private val _learning = MutableStateFlow<LearnRun?>(null)
    val learning: StateFlow<LearnRun?> = _learning.asStateFlow()
    private var learningJob: Job? = null
    private var runs = 0

    fun learnNow() {
        if (learningJob?.isActive == true) return
        _learning.value = LearnRun(++runs, emptyList())
        learningJob = viewModelScope.launch {
            var fitted: Int? = null
            fun add(scene: LearnScene) = _learning.update { it?.copy(scenes = it.scenes + scene) }
            val before = learnDao.latestModelVersion()
            runCatching {
                weekly.run { step ->
                    // The result waits until it is known that the training before it was kept.
                    if (step is LearnStep.Fitting) fitted = step.launches
                    if (step !is LearnStep.Done) add(LearnScene.Step(step))
                }
            }.onSuccess { done ->
                val launches = fitted
                if (launches != null && learnDao.latestModelVersion() == before) {
                    add(LearnScene.Stopped("Learning from ${countWords(launches, "launch", "launches")} didn't work. What Augur knew before is still in use."))
                } else {
                    add(LearnScene.Step(done))
                }
                refreshLearned()
            }.onFailure {
                if (it is CancellationException) throw it
                Log.w(TAG, "learning failed", it)
                add(LearnScene.Stopped("${it.why()} What Augur knew before is still in use."))
            }
        }
    }

    /** The page has played [run] to its end, or its failure was put aside. */
    fun learningSeen(run: LearnRun) { _learning.update { if (it?.id == run.id) null else it } }

    // ---------------------------------------------------------------- places

    private val here = MutableStateFlow<Long?>(null)

    val places: StateFlow<List<PlaceRow>?> = combine(placeDao.places(), homeDao.appMeta(), catalog.apps, here, ::placeRows).shown(null)

    fun renamePlace(place: Place, name: String) {
        val next = name.trim().ifEmpty { null }
        if (next == place.name) return
        viewModelScope.launch { placeDao.updatePlace(place.copy(name = next)) }
        tell(if (next == null) "Name removed" else "Named $next") { viewModelScope.launch { placeDao.updatePlace(place) } }
    }

    fun allowAt(place: Place, app: BlockedApp) {
        viewModelScope.launch {
            val meta = homeDao.appMeta(app.pkg) ?: return@launch
            homeDao.upsertAppMeta(meta.copy(excludedPlaces = meta.excludedPlaces - place.id))
            tell("${app.label} allowed", "at ${placeInWords(place)}") {
                viewModelScope.launch { homeDao.appMeta(app.pkg)?.let { homeDao.upsertAppMeta(it.copy(excludedPlaces = (it.excludedPlaces + place.id).distinct())) } }
            }
        }
    }

    // ---------------------------------------------------------------- wallpaper

    val wallpaperChoices: StateFlow<WallpaperChoices?> = settings.data.map { s ->
        WallpaperChoices(
            HomeTextChoice.entries.getOrElse(s.wallpaper.homeText) { HomeTextChoice.AUTO },
            RhythmStyle.entries.getOrElse(s.wallpaper.rhythmStyle) { RhythmStyle.RING },
            s.wallpaper.rhythmRise,
        )
    }.shown(null)

    private val _wallpaper = MutableStateFlow<WallpaperNow?>(null)
    val wallpaper: StateFlow<WallpaperNow?> = _wallpaper.asStateFlow()
    private val _photo = MutableStateFlow<Photo?>(null)
    val photo: StateFlow<Photo?> = _photo.asStateFlow()

    val rhythmWallpaper get() = wallpapers.rhythm

    private fun refreshWallpaper() { viewModelScope.launch { readWallpaper() } }

    private suspend fun readWallpaper() {
        val set = settings.data.first().wallpaper
        _wallpaper.value = wallpapers.now(HomeTextChoice.entries.getOrElse(set.homeText) { HomeTextChoice.AUTO }, set)
    }

    private fun updateWallpaper(change: WallpaperSettings.Builder.() -> Unit) {
        viewModelScope.launch {
            settings.updateData { it.toBuilder().setWallpaper(it.wallpaper.toBuilder().apply(change)).build() }
            readWallpaper()
        }
    }

    fun setHomeText(choice: HomeTextChoice) = updateWallpaper { homeText = choice.ordinal }
    fun setRhythmStyle(style: RhythmStyle) = updateWallpaper { rhythmStyle = style.ordinal }
    fun setRhythmRise(on: Boolean) = updateWallpaper { rhythmRise = on }

    fun openPhoto(uri: Uri) {
        _photo.value = Photo.Opening
        viewModelScope.launch {
            val image = wallpapers.open(uri)
            // Put aside while it was being read.
            if (_photo.value == Photo.Opening) _photo.value = image?.let { Photo.Placing(it) } ?: Photo.Unreadable
        }
    }

    /** One of Augur's own, as wide as it is shown. */
    suspend fun picture(picture: Picture, px: Int): Bitmap = wallpapers.picture(picture, px)

    fun openPicture(picture: Picture) { viewModelScope.launch { _photo.value = Photo.Placing(wallpapers.picture(picture), picture = picture) } }

    fun closePhoto() { _photo.value = null }

    fun setPhoto(crop: CropRect, target: WallpaperTarget) {
        val placing = _photo.value as? Photo.Placing ?: return
        if (placing.setting != null) return
        _photo.value = placing.copy(setting = Setting(target, crop.right - crop.left, crop.bottom - crop.top), refused = false)
        viewModelScope.launch {
            val id = wallpapers.set(placing.image, crop, target)
            if (id != 0) {
                if (target != WallpaperTarget.LOCK) settings.updateData {
                    it.toBuilder().setWallpaper(it.wallpaper.toBuilder().setPicture(placing.picture?.name.orEmpty()).setPictureId(if (placing.picture == null) 0 else id)).build()
                }
                readWallpaper()
                _photo.value = null
                tell(placing.picture?.let { "${it.label} is set" } ?: "Wallpaper set", "on ${target.words}")
            } else {
                _photo.value = placing.copy(refused = true)
            }
        }
    }

    // ---------------------------------------------------------------- permissions

    private val _permissions = MutableStateFlow(permissionsReader.read())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    fun refreshPermissions() {
        val now = permissionsReader.read()
        if (now.activityRecognition && !_permissions.value.activityRecognition) motionTracker.register()
        _permissions.value = now
        readLock()
    }

    // ---------------------------------------------------------------- data

    private val _kept = MutableStateFlow<Kept?>(null)
    val kept: StateFlow<Kept?> = _kept.asStateFlow()
    private val _dataWork = MutableStateFlow<DataWork?>(null)
    val dataWork: StateFlow<DataWork?> = _dataWork.asStateFlow()

    fun refreshKept() { viewModelScope.launch { _kept.value = readKept() } }

    private suspend fun readKept(): Kept = withContext(Dispatchers.IO) {
        val times = log.launchTimesSince(0)
        val file = context.getDatabasePath(AugurDatabase.NAME)
        Kept(
            launches = times.size,
            since = times.firstOrNull() ?: maintenance.firstEventTs(),
            events = log.eventCount(),
            notifications = log.notificationCount(),
            places = placeDao.allPlaces().size,
            bytes = listOf(file, File("${file.path}-wal")).sumOf { it.length() },
            retentionDays = settings.data.first().retentionDays,
        )
    }

    /** Keeping less deletes what is older at once, so it is asked first when there is something to delete. */
    fun chooseRetention(days: Int) {
        viewModelScope.launch {
            val older = if (days == 0) 0 else log.launchTimesSince(0).let { times -> val cut = clock.millis() - days * LogRetention.DAY_MS; times.count { it < cut } }
            if (older > 0) _dataWork.value = DataWork.AskRetention(days, older) else keepFor(days)
        }
    }

    fun keepFor(days: Int): Unit = work(DataWork.Pruning(days), { DataWork.Failed("The old rows couldn't be deleted", it) { keepFor(days) } }) {
        retention.set(days)
        tell(if (days == 0) "Kept for good" else "Kept for ${retentionWords(days)}")
        refreshLearned()
    }

    fun export() = work(DataWork.Exporting(_kept.value?.bytes), { DataWork.Failed("The copy couldn't be written", it, ::export) }) {
        val file = exporter.export()
        results.trySend(Told.Share(file))
        file.length()
    }

    fun erase() = work(DataWork.Erasing(_kept.value), { DataWork.Failed("Nothing was erased", it, ::erase) }) {
        eraser.erase()
        tell("Erased", "Augur starts again from now")
        refreshLearned()
    }

    fun dismissWork() { _dataWork.value = null }

    /** One job at a time. A job that returns the size of a copy leaves that behind. */
    private fun work(now: DataWork, failed: (String) -> DataWork, job: suspend () -> Any) {
        if (_dataWork.value?.running == true) return
        _dataWork.value = now
        viewModelScope.launch {
            runCatching { job() }
                .onSuccess { result -> _kept.value = readKept(); _dataWork.value = (result as? Long)?.let(DataWork::Exported) }
                .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "$now failed", it); _dataWork.value = failed(it.why()) }
        }
    }

    // ---------------------------------------------------------------- log

    private val dayStart = MutableStateFlow(startOfToday())
    private fun startOfToday() = LocalDate.now(clock.withZone(zone)).atStartOfDay(zone).toInstant().toEpochMilli()

    private val _usageRead = MutableStateFlow<UsageRead?>(null)
    val usageRead: StateFlow<UsageRead?> = _usageRead.asStateFlow()
    /** The newest thing in the log, for the way in from the first page. */
    val readUpTo: StateFlow<Long?> = settings.data.map { it.lastIngestedTs }.shown(null)
    private val notifications = MutableStateFlow(0)

    val today: StateFlow<LogState?> = combine(
        dayStart.flatMapLatest(log::launchesSince), log.gaps(), combine(placeDao.places(), here, ::Pair), settings.data, combine(catalog.apps, notifications, ::Pair),
    ) { launches, gaps, (places, here), s, (apps, notes) ->
        val byPkg = apps.associateBy { it.pkg }
        val byId = places.associateBy { it.id }
        LogState(
            rows = launches.map { l ->
                LogRow(l.launchId, clockWords(l.ts, zone), byPkg[l.pkg]?.label ?: l.pkg, byPkg[l.pkg], launchWords(l, { placeInWords(byId[it]) }, { byPkg[it]?.label ?: it }))
            },
            hours = hoursOf(launches.map { it.ts }, zone),
            gaps = gaps.map { LogGap(it.ts, log.firstEventAfter(it.ts)) },
            place = here?.let { byId[it] }?.let(::placeName) ?: "Not known",
            motion = motionWords(Motion.entries.firstOrNull { it.name == s.motion } ?: Motion.UNKNOWN),
            notifications = notes,
        )
    }.shown(null)

    fun readUsage() {
        if (_usageRead.value is UsageRead.Reading) return
        refreshPermissions()
        dayStart.value = startOfToday()
        if (!permissions.value.usageAccess) { _usageRead.value = UsageRead.NotAllowed; return }
        viewModelScope.launch {
            _usageRead.value = UsageRead.Reading(settings.data.first().lastIngestedTs)
            runCatching { ingestor.ingest().also { placeRepository.recluster() } }
                .onSuccess { _usageRead.value = UsageRead.Done(clock.millis(), it) }
                .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "can't read usage", it); _usageRead.value = UsageRead.Failed(it.why()) }
            here.value = sampler.place()
            notifications.value = log.notificationCount()
        }
    }

    private fun Throwable.why(): String = message?.let { "Android said: ${it.trimEnd('.')}." } ?: "Android didn't say why."

    private companion object { const val TAG = "AugurSettings" }
}
