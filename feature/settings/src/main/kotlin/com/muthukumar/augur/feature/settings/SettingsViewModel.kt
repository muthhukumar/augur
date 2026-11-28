@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.muthukumar.augur.feature.settings

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.EngineFlags
import com.muthukumar.augur.core.context.ModeDetectionJob
import com.muthukumar.augur.core.context.RungOverrides
import com.muthukumar.augur.core.context.ThresholdsUpdater
import com.muthukumar.augur.core.data.EvalDao
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.LearnDao
import com.muthukumar.augur.core.data.Mode
import com.muthukumar.augur.core.data.ModelInfo
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.Tuning
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.engine.Rung
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import com.muthukumar.augur.core.context.ababSchedule
import com.muthukumar.augur.core.context.armAt
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** One rung's row in Settings → Intelligence. */
data class RungRow(
    val rung: Rung,
    val on: Boolean,
    /** Why, from the latest replay against the +2-point rule (or "Not replayed yet"). */
    val reason: String,
    /** "Top-4 55.8%  +3.4", or "Not run" when replay didn't compare. */
    val numbers: String,
    /** 0 Auto, 1 On, 2 Off. */
    val override: Int,
    /** L0 is always on: no override. */
    val fixed: Boolean,
    /** L4's model line ("Model v3 · trained 23 Nov · 4,203 examples"), if this is L4. */
    val detail: String? = null,
)

data class IntelligenceState(
    val header: String,
    val rungs: List<RungRow>,
    val modes: String,
    val modesDetail: String,
    /** A confirmed mode exists: the chip, dock and widget can follow it. */
    val modesOn: Boolean,
    val tuning: Tuning,
)

/** A mode as Settings lists it. */
data class ModeRow(val mode: Mode, val label: String)

data class WidgetChoice(val id: Int, val label: String)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    evalDao: EvalDao,
    private val learn: LearnDao,
    private val placeDao: PlaceDao,
    private val homeDao: HomeDao,
    private val catalog: AppCatalog,
    private val overrides: RungOverrides,
    private val thresholds: ThresholdsUpdater,
    private val experiment: com.muthukumar.augur.core.context.ExperimentControl,
    private val metrics: com.muthukumar.augur.core.context.MetricsSource,
    private val scorecard: com.muthukumar.augur.core.context.Scorecard,
    private val log: com.muthukumar.augur.core.data.LogDao,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {

    private val day = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm").withZone(zone)
    private val date = DateTimeFormatter.ofPattern("d MMM").withZone(zone)

    val intelligence: StateFlow<IntelligenceState?> =
        combine(settings.data, evalDao.latestRun(), learn.latestModelInfo(), learn.modes()) { s, run, model, modes ->
            intelligenceState(s, run, model, modes, zone)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val places: StateFlow<List<Place>> = placeDao.places().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val modes: StateFlow<List<ModeRow>> = combine(learn.modes(), placeDao.places()) { all, places ->
        val names = places.associate { it.id to it.name }
        all.map { ModeRow(it, ModeDetectionJob.label(it) { id -> names[id] }) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val detection: StateFlow<String> = settings.data.map { s ->
        if (s.modeDetectionTs == 0L) "Routines are looked for weekly, while the phone charges."
        else "Last checked ${day.format(Instant.ofEpochMilli(s.modeDetectionTs))}: ${s.modeDetectionSummary}."
    }.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val apps: StateFlow<List<AppEntry>> = catalog.apps

    val widgets: StateFlow<List<WidgetChoice>> = homeDao.widgets().map { slots ->
        val awm = AppWidgetManager.getInstance(context)
        slots.mapNotNull { w -> awm.getAppWidgetInfo(w.appWidgetId)?.let { WidgetChoice(w.appWidgetId, it.loadLabel(context.packageManager)) } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Re-read on every open of Experiment or Scorecard (the metrics come from the raw tables). */
    private val refresh = MutableStateFlow(0)
    fun refresh() { refresh.value++ }

    val experimentState: StateFlow<ExperimentState?> = combine(settings.data, refresh) { s, _ -> s }.mapLatest { s ->
        val now = clock.millis()
        val schedule = s.ababSchedule()
        val verdict = schedule?.let { com.muthukumar.augur.eval.Abab.evaluate(it, metrics.load(it.startTs, minOf(now, it.endTs)), now) }
        experimentState(schedule, verdict, now, EngineFlags.of(s).enabled.sortedBy { it.ordinal }.joinToString(", ") { it.name }, zone)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val scorecardState: StateFlow<ScorecardState?> = refresh.mapLatest {
        val now = clock.millis()
        val w = scorecard.weeks(now)
        val labels = catalog.apps.value.associate { it.pkg to it.label }
        val time = DateTimeFormatter.ofPattern("EEE HH:mm").withZone(zone)
        val corrections = log.correctionsBetween(w.thisWeekStart, now + 1).sortedByDescending { it.ts }.map {
            val pkg = it.pkg?.substringBefore('/')
            CorrectionRow(labels[pkg] ?: pkg ?: "Unknown app", if (it.kind == com.muthukumar.augur.core.data.FeedbackKind.NOT_NOW) "Not now" else "Never here", time.format(Instant.ofEpochMilli(it.ts)))
        }
        scorecardState(w.thisWeek, w.lastWeek, w.thisWeekStart, corrections, zone)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun startExperiment() = viewModelScope.launch { experiment.start() }
    fun stopExperiment() = viewModelScope.launch { experiment.stop() }

    private val _rebuilding = MutableStateFlow(false)
    /** True while a half-life change rebuilds the counts. */
    val rebuilding: StateFlow<Boolean> = _rebuilding.asStateFlow()

    // ---------------------------------------------------------------- Intelligence

    fun setOverride(rung: Rung, value: Int) = viewModelScope.launch { overrides.set(rung, value) }

    fun setTuning(t: Tuning) = viewModelScope.launch {
        _rebuilding.value = true
        try {
            thresholds.set(t)
        } finally {
            _rebuilding.value = false
        }
    }

    // ---------------------------------------------------------------- Places and modes

    fun renamePlace(place: Place, name: String) = viewModelScope.launch {
        placeDao.updatePlace(place.copy(name = name.trim().ifEmpty { null }))
    }

    fun mode(id: Long): ModeRow? = modes.value.firstOrNull { it.mode.id == id }

    fun confirm(m: Mode) = viewModelScope.launch { learn.updateMode(m.copy(confirmed = true, confirmedTs = clock.millis())) }

    fun rename(m: Mode, name: String) = viewModelScope.launch {
        name.trim().takeIf { it.isNotEmpty() }?.let { learn.updateMode(m.copy(name = it)) }
    }

    /** Up to 5 apps, in order; empty = the main dock. */
    fun setDock(m: Mode, pkgs: List<String>) = viewModelScope.launch { learn.updateMode(m.copy(dockPkgs = pkgs.take(5))) }

    fun setWidget(m: Mode, widgetId: Int?) = viewModelScope.launch { learn.updateMode(m.copy(widgetId = widgetId)) }

    /** Deleted modes are never proposed again. */
    fun delete(m: Mode) = viewModelScope.launch {
        learn.deleteMode(m.id)
        settings.updateData { if (m.signature in it.modeDeclinedList) it else it.toBuilder().addModeDeclined(m.signature).build() }
    }

    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)
}

/**
 * Settings → Intelligence from the stored flag decision, the latest replay run, L4's model and the
 * modes: each rung's on/off, its reason against the +2-point rule, and the numbers it compared.
 */
internal fun intelligenceState(s: AugurSettings, run: List<ReplayResult>, model: ModelInfo?, modes: List<Mode>, zone: ZoneId): IntelligenceState {
    val day = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm").withZone(zone)
    val date = DateTimeFormatter.ofPattern("d MMM").withZone(zone)
    val header = run.firstOrNull()?.let {
        "Last replay ${day.format(Instant.ofEpochMilli(it.runTs))} · held-out week ${date.format(Instant.ofEpochMilli(it.windowStart))}–${date.format(Instant.ofEpochMilli(it.windowEnd))}"
    } ?: "No replay yet. It runs weekly while the phone charges and is idle."
    val states = s.rungsList.associateBy { it.rung }
    val armA = s.armAt(System.currentTimeMillis()) == com.muthukumar.augur.core.data.ExperimentArm.A
    val enabled = EngineFlags.of(s).enabled
    val l0Top4 = run.firstOrNull { it.scope == "HOME" && it.rung == "L0" && it.nEvents > 0 }?.top4
    val rows = Rung.entries.map { r ->
        val st = states[r.name]
        val numbers = when {
            r == Rung.L0 -> l0Top4?.let { "Top-4 %.1f%%".format(it) } ?: "Not run"
            st != null && st.top4Without >= 0 -> "Top-4 %.1f%%  %+.1f".format(st.top4With, st.top4With - st.top4Without)
            else -> "Not run"
        }
        RungRow(
            rung = r,
            on = r in enabled,
            reason = st?.reason ?: if (r == Rung.L0) "Baseline. Always on." else "Not replayed yet. Off until replay shows it helps.",
            numbers = numbers,
            override = st?.override ?: 0,
            fixed = r == Rung.L0,
            detail = if (r == Rung.L4) l4Detail(model, date) else null,
        )
    }
    val confirmed = modes.count { it.confirmed }
    val proposed = modes.size - confirmed
    return IntelligenceState(
        header = if (armA) "$header. Experiment week A: only L0 ranks the row this week." else header,
        rungs = rows,
        modes = when {
            confirmed > 0 -> "$confirmed confirmed" + if (proposed > 0) " · $proposed proposed" else ""
            proposed > 0 -> "$proposed proposed"
            else -> "None yet"
        },
        modesDetail = if (s.modeDetectionTs == 0L) "Not run yet: routines are looked for weekly." else s.modeDetectionSummary,
        modesOn = confirmed > 0,
        tuning = Tuning.of(s),
    )
}

private fun l4Detail(m: ModelInfo?, date: DateTimeFormatter): String = if (m == null) "No model yet: trained weekly on the last 8 weeks." else
    "Model v${m.version} · trained ${date.format(Instant.ofEpochMilli(m.trainedTs))} on %,d examples".format(m.examples) +
        (m.replayTop4?.let { " · replay top-4 %.1f%%".format(it) } ?: "")
