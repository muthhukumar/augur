package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.AppScope
import com.muthukumar.augur.core.context.HomeSession
import com.muthukumar.augur.core.context.RowController
import com.muthukumar.augur.core.data.Cell
import com.muthukumar.augur.core.data.Feedback
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.ProviderSize
import com.muthukumar.augur.core.data.SpanLimits
import com.muthukumar.augur.core.data.WidgetGrid
import com.muthukumar.augur.core.data.WidgetSlot
import com.muthukumar.augur.core.data.WidgetSlots
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/** A widget on the grid. [info] is null when its app is gone. */
data class HomeWidget(
    val id: Int,
    val info: AppWidgetProviderInfo?,
    val pkg: String,
    val label: String,
    val appLabel: String,
    val pinnedUntil: Long?,
    /** Sizes it may take on this grid, in cells. */
    val limits: SpanLimits,
)

/** One place on the grid: a widget alone, or a stack of them that shares [cell]. */
data class WidgetGroup(val key: Int, val cell: Cell, val members: List<HomeWidget>) {
    val isStack get() = members.size > 1
    val limits: SpanLimits get() = members.drop(1).fold(members.first().limits) { a, w -> a.intersect(w.limits) }
}

/** The grid as measured on this screen: [cols] columns of [cellW] × [cellH] dp, at most [maxRows] rows. */
data class GridSpec(val cols: Int, val cellW: Float, val cellH: Float, val maxRows: Int)

/** The widgets on home: where they sit, how they change, and what you do with them. Every change is saved at once. */
@Singleton
class HomeWidgets @Inject constructor(
    @ApplicationContext private val context: Context,
    private val homeDao: HomeDao,
    private val log: LogDao,
    private val session: HomeSession,
    private val rows: RowController,
    private val host: WidgetHost,
    catalog: AppCatalog,
    @AppScope private val scope: CoroutineScope,
    private val clock: Clock,
    private val zone: ZoneId,
) : WidgetKeeper {
    private val _grid = MutableStateFlow<GridSpec?>(null)
    /** The grid's measure on this screen; null until home is laid out once. */
    val grid: StateFlow<GridSpec?> = _grid.asStateFlow()

    /** The saved slots, made valid for this grid: what every change starts from. */
    @Volatile private var slots: List<WidgetSlot> = emptyList()

    val groups: StateFlow<List<WidgetGroup>> = combine(homeDao.widgets(), _grid.filterNotNull(), catalog.apps) { saved, spec, apps ->
        val valid = WidgetSlots.normalize(saved, spec.cols) { defaultSpans(it, spec) }
        // Rows from a grid with more columns are saved once in their new place.
        if (valid != saved) scope.launch { homeDao.upsertWidgets(valid) }
        slots = valid
        WidgetSlots.groups(valid).map { g -> WidgetGroup(g.first().stack, with(WidgetSlots) { g.first().cell }, g.map { it.toWidget(apps, spec) }) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Home measured the grid: [widthDp] wide on a screen [screenWidthDp] wide, with [roomDp] of height left for it. */
    fun measured(widthDp: Float, screenWidthDp: Float, roomDp: Float) {
        val cols = WidgetGrid.columns(screenWidthDp)
        val cellW = widthDp / cols
        val cellH = WidgetGrid.cellHeight(cellW)
        val spec = GridSpec(cols, cellW, cellH, maxRows = (roomDp / cellH + 0.01f).toInt().coerceAtLeast(1))
        if (spec != _grid.value) _grid.value = spec
    }

    // ---------------------------------------------------------------- changing it

    private fun save(next: List<WidgetSlot>) {
        slots = next
        scope.launch { homeDao.upsertWidgets(next) }
    }

    /** A bound widget joins the grid at the first free spot, at its default size. */
    fun add(id: Int, info: AppWidgetProviderInfo) {
        val spec = _grid.value ?: return
        val order = (slots.maxOfOrNull { it.order } ?: -1) + 1
        val l = limitsOf(info, spec)
        save(WidgetSlots.add(slots, WidgetSlot(id, info.provider.flattenToString(), order, null), l.defX to l.defY, null, spec.cols))
    }

    override fun remove(id: Int) {
        val left = WidgetSlots.remove(slots, id)
        slots = left
        scope.launch {
            homeDao.deleteWidget(id)
            homeDao.upsertWidgets(left)
            host.delete(id)
        }
    }

    /** Group [key] moved or resized to [cell]; widgets in the way move to free spots. */
    override fun place(key: Int, cell: Cell) {
        val spec = _grid.value ?: return
        save(WidgetSlots.move(slots, key, cell, spec.cols))
    }

    /** Group [key] takes [spanX] × [spanY] cells, kept inside the grid. */
    fun resize(key: Int, spanX: Int, spanY: Int) {
        val spec = _grid.value ?: return
        val old = groups.value.firstOrNull { it.key == key }?.cell ?: return
        place(key, Cell(old.col.coerceAtMost(spec.cols - spanX), old.row.coerceAtMost((spec.maxRows - spanY).coerceAtLeast(0)), spanX, spanY))
    }

    /** Group [moving] dropped on group [target]: they become one stack. */
    override fun stack(moving: Int, target: Int) = save(WidgetSlots.join(slots, moving, target))

    /** Widget [id] leaves its stack for the first free spot. */
    fun unstack(id: Int) {
        val spec = _grid.value ?: return
        save(WidgetSlots.split(slots, id, spec.cols) { defaultSpans(it, spec) })
    }

    fun pin(w: HomeWidget, on: Boolean) {
        scope.launch { homeDao.pinWidget(w.id, if (on) clock.millis() + PIN_MS else null) }
        if (on) feedback(FeedbackKind.WIDGET_PIN, w)
    }

    // ---------------------------------------------------------------- what a stack shows

    /** The widget a stack shows on return home: a pinned one until its pin runs out, else the one ranked first. */
    override fun best(g: WidgetGroup): Int? {
        val now = clock.millis()
        g.members.firstOrNull { (it.pinnedUntil ?: 0) > now }?.let { return it.id }
        val ids = g.members.map { it.id }.toSet()
        return rows.latest()?.widgets?.firstOrNull { it.widgetId in ids }?.widgetId
    }

    /** Why a stack shows [w]: its pin, or the reason it ranks where it does now. */
    fun why(w: HomeWidget): String {
        w.pinnedUntil?.takeIf { it > clock.millis() }?.let { return "Stays until ${TIME.withZone(zone).format(Instant.ofEpochMilli(it))}" }
        return rows.latest()?.widgets?.firstOrNull { it.widgetId == w.id }?.why ?: "The stack learns from what you tap, keep and swipe away"
    }

    // ---------------------------------------------------------------- what you do with them

    private var visitStart = 0L
    private var used = false
    /** Per group: the widget showing and since when. */
    private val showing = HashMap<Int, Pair<HomeWidget, Long>>()

    fun onShown() { visitStart = clock.millis(); used = false }

    /** Something was opened from home on this visit: it wasn't a visit for a widget. */
    fun onLaunch() { used = true }

    /** Group [group] shows [w] from now; null when the group is gone. */
    override fun shown(group: Int, w: HomeWidget?) {
        if (w == null) showing.remove(group)
        else if (showing[group]?.first?.id != w.id) showing[group] = w to clock.millis()
    }

    /** Home was left: a widget looked at for [DWELL_MS] on a visit that opened nothing was what you came for. */
    fun onHidden() {
        if (used) return
        val now = clock.millis()
        for ((w, since) in showing.values) if (w.info != null && now - maxOf(since, visitStart) >= DWELL_MS) feedback(FeedbackKind.WIDGET_DWELL, w)
    }

    override fun tapped(w: HomeWidget) { used = true; feedback(FeedbackKind.WIDGET_TAP, w) }
    override fun swiped(w: HomeWidget) = feedback(FeedbackKind.WIDGET_SWIPE, w)

    private fun feedback(kind: FeedbackKind, w: HomeWidget) {
        scope.launch { log.insertFeedback(Feedback(0, clock.millis(), kind, w.pkg, w.id, session.contextId())) }
    }

    // ---------------------------------------------------------------- sizes

    private fun defaultSpans(s: WidgetSlot, spec: GridSpec): Pair<Int, Int> =
        host.info(s.appWidgetId)?.let { limitsOf(it, spec) }?.let { it.defX to it.defY } ?: (2 to 2)

    /** The provider's sizes in cells of this grid. */
    fun limitsOf(info: AppWidgetProviderInfo, spec: GridSpec): SpanLimits {
        val d = context.resources.displayMetrics.density
        val mode = info.resizeMode
        return WidgetGrid.limits(
            ProviderSize(
                minWidth = info.minWidth / d, minHeight = info.minHeight / d,
                minResizeWidth = info.minResizeWidth / d, minResizeHeight = info.minResizeHeight / d,
                maxResizeWidth = info.maxResizeWidth / d, maxResizeHeight = info.maxResizeHeight / d,
                resizeHorizontal = mode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0,
                resizeVertical = mode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0,
                targetCellWidth = info.targetCellWidth, targetCellHeight = info.targetCellHeight,
            ),
            spec.cols, spec.maxRows, spec.cellW, spec.cellH,
        )
    }

    private fun WidgetSlot.toWidget(apps: List<AppEntry>, spec: GridSpec): HomeWidget {
        val info = host.info(appWidgetId)
        val pkg = info?.provider?.packageName ?: ComponentName.unflattenFromString(provider)?.packageName ?: provider
        val appLabel = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
        return HomeWidget(
            id = appWidgetId, info = info, pkg = pkg,
            label = info?.loadLabel(context.packageManager) ?: appLabel, appLabel = appLabel, pinnedUntil = pinnedUntil,
            // A widget whose app is gone keeps its cell.
            limits = info?.let { limitsOf(it, spec) } ?: SpanLimits(spanX, spanY, spanX, spanY, spanX, spanY),
        )
    }

    private companion object {
        const val PIN_MS = 60 * 60 * 1000L
        const val DWELL_MS = 2_000L
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
