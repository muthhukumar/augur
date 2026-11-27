package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.AppLauncher
import com.muthukumar.augur.core.context.HomeSession
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.Feedback
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.WidgetSlot
import com.muthukumar.augur.core.data.settings.AugurSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class StackWidget(
    val id: Int,
    val info: AppWidgetProviderInfo,
    val label: String,
    val appLabel: String,
    /** Stack height: the widget's own minimum height, capped at 220 dp (spec). */
    val heightDp: Float,
    val pinnedUntil: Long?,
)

/** A required permission that is off, and the feature it disables (spec: permission-missing state). */
enum class MissingPermission(val title: String, val body: String) {
    USAGE("Usage access is off", "No suggestions until it's back. Tap to turn it on."),
    ACTIVITY("Physical activity is off", "Augur can't tell walking from driving. Tap to turn it on."),
    LOCATION("Precise location is off", "Augur can't tell your places apart. Tap to turn it on."),
}

sealed interface HomeCard {
    data class Permission(val missing: MissingPermission) : HomeCard
    data class Gap(val gapTs: Long, val range: String) : HomeCard
    data class Message(val text: String) : HomeCard
}

/** What covers home right now. Home (the button) closes all of them. */
sealed interface Overlay {
    data object None : Overlay
    data object Search : Overlay
    data object Context : Overlay
    data object WidgetPicker : Overlay
    data class DockPicker(val slot: Int) : Overlay
}

data class ContextInfo(
    val readAt: String,
    val place: String,
    val placeDetail: String,
    val hourBlock: String,
    val hourDetail: String,
    val motion: String,
    val motionDetail: String,
    /** Rungs FlagController (or an override) has on; L0 until the first replay. */
    val rungsOn: Set<String> = setOf("L0"),
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AppCatalog,
    private val launcher: AppLauncher,
    private val session: HomeSession,
    private val permissionsReader: Permissions,
    private val homeDao: HomeDao,
    private val log: LogDao,
    private val placeDao: PlaceDao,
    private val settings: SettingsStore,
    val widgetHost: WidgetHost,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {

    val apps: StateFlow<List<AppEntry>> = catalog.apps

    private val _permissions = MutableStateFlow(permissionsReader.read())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    /** Ticks on every return home, and each minute while home is visible (pin countdown, focus). */
    private val _now = MutableStateFlow(clock.millis())
    val now: StateFlow<Long> = _now.asStateFlow()

    val dock: StateFlow<List<AppEntry?>> = combine(catalog.apps, homeDao.appMeta()) { apps, meta ->
        val byPkg = apps.associateBy { it.pkg }
        List(DOCK_SLOTS) { slot -> meta.firstOrNull { it.pinnedSlot == slot }?.let { byPkg[it.pkg] } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, List(DOCK_SLOTS) { null })

    val widgets: StateFlow<List<StackWidget>> = combine(homeDao.widgets(), catalog.apps) { slots, apps ->
        slots.mapNotNull { it.toStack(apps) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val transient = MutableStateFlow<HomeCard.Message?>(null)
    private val dismissedPermission = MutableStateFlow<MissingPermission?>(null)

    val card: StateFlow<HomeCard?> = combine(
        _permissions, log.gaps(), settings.data, transient, dismissedPermission,
    ) { p, gaps, s, message, dismissed ->
        message ?: permissionCard(p, dismissed) ?: gapCard(gaps.firstOrNull()?.ts, s)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Focus hours right now: the end time ("13:00"), or null outside focus hours. */
    val focusUntil: StateFlow<String?> = combine(settings.data, _now) { s, now -> focusUntil(s, now) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _overlay = MutableStateFlow<Overlay>(Overlay.None)
    val overlay: StateFlow<Overlay> = _overlay.asStateFlow()

    /** Provider whose bind Android refused; the picker shows the reason under it. */
    private val _bindRefused = MutableStateFlow<String?>(null)
    val bindRefused: StateFlow<String?> = _bindRefused.asStateFlow()

    fun show(o: Overlay) {
        _bindRefused.value = null
        _overlay.value = o
    }

    fun closeOverlays() {
        _overlay.value = Overlay.None
    }

    fun bindRefused(info: AppWidgetProviderInfo) {
        _bindRefused.value = info.provider.flattenToString()
    }

    fun onResume() {
        _permissions.value = permissionsReader.read()
        _now.value = clock.millis()
        transient.value = null
        session.onHomeShown(canIngest = _permissions.value.usageAccess)
    }

    fun tick() {
        _now.value = clock.millis()
    }

    // ---------------------------------------------------------------- launching

    /** Returns false if the app couldn't start; home then shows why. */
    suspend fun launch(app: AppEntry, source: LaunchSource, slot: Int?, bounds: Rect?, opts: Bundle? = null): Boolean {
        val ok = launcher.launch(app, source, slot, bounds, opts)
        if (!ok) transient.value = HomeCard.Message("${app.label} isn't installed anymore.")
        return ok
    }

    suspend fun launch(s: ShortcutEntry, bounds: Rect?, opts: Bundle? = null): Boolean {
        val ok = launcher.launch(s, LaunchSource.SEARCH, null, bounds, opts)
        if (!ok) transient.value = HomeCard.Message("${s.label} isn't available anymore.")
        return ok
    }

    suspend fun shortcuts(): List<ShortcutEntry> = catalog.shortcuts()
    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)
    suspend fun icon(s: ShortcutEntry, px: Int): Bitmap? = catalog.shortcutIcon(s, px)

    // ---------------------------------------------------------------- dock

    /** Puts [app] in dock [slot], replacing whatever was there. */
    fun pinToDock(app: AppEntry, slot: Int) = viewModelScope.launch {
        homeDao.unpin(app.pkg)
        homeDao.clearSlot(slot)
        val meta = homeDao.appMeta(app.pkg) ?: AppMeta(app.pkg, app.label, app.installedTs, null, false, emptyList())
        homeDao.upsertAppMeta(meta.copy(label = app.label, pinnedSlot = slot))
        _overlay.value = Overlay.None
    }

    fun unpin(app: AppEntry) = viewModelScope.launch { homeDao.unpin(app.pkg) }

    // ---------------------------------------------------------------- widgets

    fun addWidget(id: Int, info: AppWidgetProviderInfo) = viewModelScope.launch {
        val order = (homeDao.widgetList().maxOfOrNull { it.order } ?: -1) + 1
        homeDao.upsertWidget(WidgetSlot(id, info.provider.flattenToString(), order, null))
        _overlay.value = Overlay.None
    }

    fun removeWidget(id: Int) = viewModelScope.launch {
        homeDao.deleteWidget(id)
        widgetHost.delete(id)
    }

    fun pinWidget(w: StackWidget) = viewModelScope.launch {
        homeDao.pinWidget(w.id, clock.millis() + PIN_MS)
        feedback(FeedbackKind.WIDGET_PIN, w)
        _now.value = clock.millis()
    }

    fun unpinWidget(w: StackWidget) = viewModelScope.launch { homeDao.pinWidget(w.id, null) }

    fun widgetTapped(w: StackWidget) = viewModelScope.launch { feedback(FeedbackKind.WIDGET_TAP, w) }
    fun widgetSwiped(w: StackWidget) = viewModelScope.launch { feedback(FeedbackKind.WIDGET_SWIPE, w) }

    private suspend fun feedback(kind: FeedbackKind, w: StackWidget) {
        log.insertFeedback(Feedback(0, clock.millis(), kind, w.info.provider.packageName, w.id, session.contextId()))
    }

    private fun WidgetSlot.toStack(apps: List<AppEntry>): StackWidget? {
        val info = widgetHost.info(appWidgetId) ?: return null
        val pm = context.packageManager
        val density = context.resources.displayMetrics.density
        // Rows the provider asks for, at the design's 88 dp per row (a 4 × 2 agenda is 176 dp);
        // without a target, rows from its minimum height (the launcher cell formula).
        val minH = info.minHeight / density
        val rows = info.targetCellHeight.takeIf { it > 0 } ?: kotlin.math.ceil((minH + 30f) / 70f).toInt()
        val height = maxOf(minH, rows * ROW_DP)
        return StackWidget(
            id = appWidgetId,
            info = info,
            label = info.loadLabel(pm),
            appLabel = apps.firstOrNull { it.pkg == info.provider.packageName }?.label ?: info.provider.packageName,
            heightDp = height.coerceIn(MIN_WIDGET_DP, MAX_WIDGET_DP),
            pinnedUntil = pinnedUntil,
        )
    }

    // ---------------------------------------------------------------- cards

    fun dismiss(card: HomeCard) = viewModelScope.launch {
        when (card) {
            is HomeCard.Message -> transient.value = null
            is HomeCard.Permission -> dismissedPermission.value = card.missing
            is HomeCard.Gap -> settings.updateData { it.toBuilder().setDismissedGapTs(card.gapTs).build() }
        }
    }

    private fun permissionCard(p: PermissionState, dismissed: MissingPermission?): HomeCard? {
        val missing = when {
            !p.usageAccess -> MissingPermission.USAGE
            !p.activityRecognition -> MissingPermission.ACTIVITY
            !p.preciseLocation -> MissingPermission.LOCATION
            else -> return null
        }
        return if (missing == dismissed) null else HomeCard.Permission(missing)
    }

    private suspend fun gapCard(gapTs: Long?, s: AugurSettings): HomeCard? {
        if (gapTs == null || gapTs <= s.dismissedGapTs || clock.millis() - gapTs > GAP_CARD_MAX_AGE_MS) return null
        val end = log.firstEventAfter(gapTs) ?: clock.millis()
        val day = DateTimeFormatter.ofPattern("EEE HH:mm").withZone(zone)
        val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        return HomeCard.Gap(gapTs, "${day.format(Instant.ofEpochMilli(gapTs))}–${time.format(Instant.ofEpochMilli(end))}")
    }

    // ---------------------------------------------------------------- context sheet

    suspend fun contextInfo(): ContextInfo {
        val screenOn = log.latestScreenOn()
        val ctx = screenOn?.let { log.context(it.contextId) }
        val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        val readAt = time.format(Instant.ofEpochMilli(ctx?.ts ?: clock.millis()))
        val place = ctx?.placeId?.let { id -> placeDao.allPlaces().firstOrNull { it.id == id } }
        val how = ctx?.hourOfWeek ?: HourOfWeek.of(clock.millis(), zone)
        val day = DAYS[how / 24]
        val h = how % 24
        val s = settings.data.first()
        val motionSince = if (s.motionSinceTs > 0) "Since ${time.format(Instant.ofEpochMilli(s.motionSinceTs))}" else "No transition yet"
        return ContextInfo(
            readAt = readAt,
            place = place?.let { it.name ?: "Place ${it.id}" } ?: "Unknown",
            placeDetail = place?.let { (if (it.bssids.isNotEmpty()) "Wi-Fi" else "Location") + " · ${it.visitCount} visits" }
                ?: "Not learned yet",
            hourBlock = "$day %02d:00–%02d:00".format(h, (h + 1) % 24),
            hourDetail = "Hour ${how + 1} of 168",
            motion = (ctx?.motion?.name ?: "UNKNOWN").lowercase().replaceFirstChar { it.uppercase() },
            motionDetail = motionSince,
            rungsOn = com.muthukumar.augur.core.context.EngineFlags.of(s).enabled.map { it.name }.toSet(),
        )
    }

    // ---------------------------------------------------------------- focus hours

    private fun focusUntil(s: AugurSettings, now: Long): String? {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        val day = t.dayOfWeek.value - 1
        val minute = t.hour * 60 + t.minute
        val f = s.focusDaysList.firstOrNull { it.day == day && it.enabled } ?: return null
        if (minute !in f.startMin until f.endMin) return null
        return "%02d:%02d".format(f.endMin / 60, f.endMin % 60)
    }

    companion object {
        const val DOCK_SLOTS = 5
        const val PIN_MS = 60 * 60 * 1000L
        const val MIN_WIDGET_DP = 72f
        const val MAX_WIDGET_DP = 220f
        const val ROW_DP = 88f
        const val GAP_CARD_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    }
}
