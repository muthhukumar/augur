package com.muthukumar.augur.feature.onboarding

import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.ColdStartSeeder
import com.muthukumar.augur.core.context.HomeSession
import com.muthukumar.augur.core.context.MotionTracker
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject

/** The steps, by the number stored in `AugurSettings.onboarding_step`. */
internal object Step {
    const val WELCOME = 1
    const val USAGE = 2
    const val PLACES = 3
    const val NOTIFICATIONS = 4
    const val DOCK = 5
    const val HOME = 6
}

/**
 * Onboarding, one ask per step. What Augur can't work without holds its step; notification access can be
 * skipped. Once Augur is the default home, the phone's own record of app use is read ([firstRead]) and
 * home opens ([ready]).
 */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionsReader: Permissions,
    private val catalog: AppCatalog,
    private val homeDao: HomeDao,
    private val log: LogDao,
    private val settings: SettingsStore,
    private val session: HomeSession,
    private val motion: MotionTracker,
    private val seeder: ColdStartSeeder,
    private val clock: Clock,
) : ViewModel() {

    val step: StateFlow<Int> = settings.data.map { it.onboardingStep.coerceIn(Step.WELCOME, Step.HOME) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Step.WELCOME)

    private val _permissions = MutableStateFlow(permissionsReader.read())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    /** The runtime prompt came back with something still denied. */
    private val _runtimeDenied = MutableStateFlow(false)
    val runtimeDenied: StateFlow<Boolean> = _runtimeDenied.asStateFlow()

    /** Null until the last 30 days are read. */
    private val _dock = MutableStateFlow<DockSetup?>(null)
    val dock: StateFlow<DockSetup?> = _dock.asStateFlow()

    /** Null until Augur is the home app. */
    private val _firstRead = MutableStateFlow<FirstRead?>(null)
    val firstRead: StateFlow<FirstRead?> = _firstRead.asStateFlow()

    /** Home can open: call [complete]. */
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    init {
        viewModelScope.launch {
            step.first { it == Step.DOCK }
            _dock.value = readDock()
        }
    }

    fun refresh() {
        val before = _permissions.value
        val now = permissionsReader.read()
        _permissions.value = now
        if (now.activityRecognition && !before.activityRecognition) motion.register()
        if (now.activityRecognition && now.preciseLocation) _runtimeDenied.value = false
    }

    fun go(to: Int) {
        viewModelScope.launch { settings.updateData { it.toBuilder().setOnboardingStep(to).build() } }
    }

    fun onRuntimeResult() {
        refresh()
        _runtimeDenied.value = !_permissions.value.run { activityRecognition && preciseLocation }
    }

    /** Notification access was granted or skipped. */
    fun notificationsAnswered() {
        viewModelScope.launch {
            settings.updateData { it.toBuilder().setNotificationStepDone(true).setOnboardingStep(Step.DOCK).build() }
        }
    }

    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)

    // ---------------------------------------------------------------- the dock

    private suspend fun readDock(): DockSetup {
        val used = readMsADay()
        val apps = catalog.apps.value.sortedByDescending { used[it.pkg] ?: 0L }.distinctBy { it.pkg }
        val pinned = homeDao.appMetaList().associate { it.pinnedSlot to it.pkg }
        val saved = List(DOCK_SLOTS) { slot -> pinned[slot]?.let { pkg -> apps.firstOrNull { it.pkg == pkg } } }
        val mostUsed = apps.filter { it.pkg in used }
        return DockSetup(if (saved.any { it != null }) saved else List(DOCK_SLOTS) { mostUsed.getOrNull(it) }, apps, used)
    }

    private suspend fun readMsADay(): Map<String, Long> {
        catalog.apps.first { it.isNotEmpty() }
        return withContext(Dispatchers.IO) {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val now = clock.millis()
            val stats = runCatching { usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - THIRTY_DAYS_MS, now) }.getOrNull().orEmpty()
            msADay(stats.map { AppTime(it.packageName, it.firstTimeStamp, it.totalTimeInForeground) }, now)
        }
    }

    fun setDock(slot: Int, app: AppEntry?) = _dock.update { it?.with(slot, app) }

    fun saveDock() {
        val dock = _dock.value ?: return
        viewModelScope.launch {
            val meta = homeDao.appMetaList().associateBy { it.pkg }
            for (pkg in meta.keys + dock.slots.mapNotNull { it?.pkg }) {
                val app = catalog.find(pkg)
                val old = meta[pkg] ?: AppMeta(pkg, app?.label ?: pkg, app?.installedTs ?: 0L, null, emptyList())
                homeDao.upsertAppMeta(
                    old.copy(label = app?.label ?: old.label, pinnedSlot = dock.slots.indexOfFirst { it?.pkg == pkg }.takeIf { it >= 0 }),
                )
            }
            go(Step.HOME)
        }
    }

    // ---------------------------------------------------------------- the first read

    /** Augur holds the home role: read the phone's usage once, then let home open. */
    fun finish() {
        if (_firstRead.value != null || _ready.value) return
        if (_permissions.value.usageAccess) read() else openHome()
    }

    /**
     * The work never waits for the screen: each step's result is only kept in view for [STEP_MS], long
     * enough to read it.
     */
    fun read() {
        _firstRead.value = FirstRead.Reading
        viewModelScope.launch {
            val shown = launch { delay(STEP_MS) }
            val found = runCatching {
                val used = readMsADay()
                val apps = seeder.seed()
                val most = catalog.apps.value.filter { it.pkg in used }.sortedByDescending { used.getValue(it.pkg) }.distinctBy { it.pkg }
                FirstRead.Found(apps, most.take(DOCK_SLOTS), used, openings = null)
            }.getOrNull()
            session.onHomeShown(canIngest = true)
            shown.join()
            if (found == null) {
                _firstRead.value = FirstRead.Failed
                return@launch
            }
            _firstRead.value = found
            delay(STEP_MS)
            session.awaitIngest(INGEST_WAIT_MS)
            _firstRead.value = found.copy(openings = log.launchCount())
            delay(STEP_MS)
            openHome()
        }
    }

    fun openHome() {
        _ready.value = true
    }

    suspend fun complete() {
        settings.updateData { it.toBuilder().setOnboarded(true).setOnboardedTs(clock.millis()).build() }
    }

    private companion object {
        const val DOCK_SLOTS = 5
        const val THIRTY_DAYS_MS = 30 * DAY_MS
        const val STEP_MS = 800L
        /** Home reads on by itself if a long log takes more than this. */
        const val INGEST_WAIT_MS = 8_000L
    }
}
