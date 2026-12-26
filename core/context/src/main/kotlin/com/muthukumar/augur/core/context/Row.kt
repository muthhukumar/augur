package com.muthukumar.augur.core.context

import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.os.Trace
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HomeLayouts
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Mode
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageSeed
import com.muthukumar.augur.core.data.WidgetSlot
import com.muthukumar.augur.engine.Bounce
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Counts
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Engine
import com.muthukumar.augur.engine.LaunchFeatures
import com.muthukumar.augur.engine.Ranked
import com.muthukumar.augur.engine.RankedBy
import com.muthukumar.augur.engine.Rung
import com.muthukumar.augur.engine.SlotAssigner
import com.muthukumar.augur.engine.TileModel
import com.muthukumar.augur.engine.render
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** One thing the row or the zero-query grid shows: an app, or a shortcut with its app, plus its "why". */
data class RowEntry(val ranked: Ranked, val app: AppEntry, val shortcut: ShortcutEntry?, val why: String?) {
    val key: String get() = ranked.cand.key
    val label: String get() = shortcut?.label ?: app.label
    val slot: Int get() = ranked.slot
}

/** A tile the actions strip offers, with its "why". */
data class TileSuggestion(val tile: Tile, val ranked: Ranked, val why: String?) {
    val key: String get() = ranked.cand.key
}

/** A widget in the stack, ranked for this moment. */
data class WidgetRank(val widgetId: Int, val pkg: String, val p: Double, val why: String?)

/**
 * Everything home shows for one moment: the row's slots (null = empty), the next ranks for its second
 * page, the best 8 for the zero-query grid, `p` per candidate key (search ties), and the widget order.
 */
data class LiveRow(
    val slots: List<RowEntry?>,
    val more: List<RowEntry>,
    val top8: List<RowEntry>,
    val p: Map<String, Double>,
    val widgets: List<WidgetRank>,
    val ctx: Ctx,
    /** The context the row was ranked in; a correction stores it, so its bucket matches this row's. */
    val snapshot: ContextSnapshot,
    val placeName: String?,
    /** Whether the row was ranked with what Augur learned or by habit alone. */
    val rankedBy: RankedBy = RankedBy.LEARNED,
    /** The confirmed mode this context matches (its chip, dock and widget), if any. */
    val mode: Mode? = null,
    /** The actions strip (launcher step 4): ranked with the row and frozen with it. */
    val tiles: List<TileSuggestion> = emptyList(),
) {
    val keys: List<String?> get() = slots.map { it?.key }
}

/**
 * When the row may change: only on a return home, never under your finger. Pure policy over
 * [prepare], so it can be tested without a ranker:
 *
 * - [onHidden] (home went out of sight): [prepare] reads everything a ranking needs in the background
 *   and returns the ranking as a function, which costs a couple of milliseconds to call.
 * - [onShown] (from `onResume`, on the main thread): that function ranks for *this* moment, so the
 *   first frame has a row for now and not for the time home was left. A second pass, after
 *   [beforeRefine], knows what was opened in between. It may replace the row once, before the first
 *   touch and within [refineMs]; the quickest 2% of taps come after 600 ms.
 * - [clear] (a correction) empties only that slot.
 *
 * [row] is what home shows and changes only on those three events. [latest] is the freshest
 * ranking, for what isn't on screen (corrections' context, the search grid, widget order).
 */
class RowGate(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val prepare: suspend () -> (() -> LiveRow?)?,
    private val beforeRefine: suspend () -> Unit = {},
    private val refineMs: Long = 500L,
) {
    private val _row = MutableStateFlow<LiveRow?>(null)
    val row: StateFlow<LiveRow?> = _row.asStateFlow()

    @Volatile var latest: LiveRow? = null
        private set

    @Volatile private var ready: (() -> LiveRow?)? = null
    @Volatile private var visible = false
    @Volatile private var visibleSince = 0L
    @Volatile private var touched = false
    private var job: Job? = null

    fun onHidden() {
        visible = false
        job?.cancel()
        job = scope.launch { ready = prepare() }
    }

    /**
     * [bounced] (step 5 idea 2): the key of a row app that was tapped and left at once, again. On this
     * return its slot goes to the next candidate the row doesn't show, before the first frame.
     */
    fun onShown(bounced: String? = null) {
        visible = true
        touched = false
        visibleSince = now()
        val next = ready?.invoke() ?: _row.value?.takeIf { bounced != null }
        // The bounced app's slot (0-based), so the refinement below fills it too.
        val bouncedSlot = bounced?.let { b -> next?.slots?.indexOfFirst { it?.key == b }?.takeIf { it >= 0 } }
        next?.let { publish(if (bounced == null) it else it.replacing(bounced)) }
        ready = null
        job?.cancel()
        job = scope.launch {
            beforeRefine()
            val rank = prepare() ?: return@launch
            val fresh = rank()?.let { f -> bouncedSlot?.let { f.filling(it) } ?: f } ?: return@launch
            latest = fresh
            val current = _row.value
            when {
                current == null -> publish(fresh) // first fill after the process started: nothing to keep still
                !visible -> ready = rank
                !touched && now() - visibleSince <= refineMs && fresh.keys != current.keys -> publish(fresh)
            }
        }
    }

    fun onTouch() {
        touched = true
    }

    fun clear(key: String) {
        _row.update { it?.without(key) }
        latest = latest?.without(key)
    }

    private fun publish(r: LiveRow) {
        _row.value = r
        latest = r
    }

    /** [key]'s slot goes to the best candidate behind the row (ranks 5–8 first); the rest stay put. */
    private fun LiveRow.replacing(key: String): LiveRow {
        val i = slots.indexOfFirst { it?.key == key }
        if (i < 0) return without(key)
        val onRow = slots.mapNotNull { it?.key }.toSet()
        val next = more.firstOrNull { it.key != key && it.key !in onRow }
        val moved = next?.let { it.copy(ranked = it.ranked.copy(slot = i + 1)) }
        return copy(
            slots = slots.mapIndexed { j, e -> if (j == i) moved else e },
            more = more.filter { it.key != key && it.key != next?.key },
            top8 = top8.filter { it.key != key },
        )
    }

    /** Slot [i] (0-based), if the ranking left it empty, takes the best of ranks 5–8 (a bounce's slot is never left blank). */
    private fun LiveRow.filling(i: Int): LiveRow {
        if (i >= slots.size || slots[i] != null) return this
        val next = more.firstOrNull() ?: return this
        return copy(
            slots = slots.mapIndexed { j, e -> if (j == i) next.copy(ranked = next.ranked.copy(slot = i + 1)) else e },
            more = more.drop(1),
        )
    }

    private fun LiveRow.without(key: String) = copy(
        slots = slots.map { e -> e?.takeIf { it.key != key } },
        more = more.filter { it.key != key },
        top8 = top8.filter { it.key != key },
        tiles = tiles.filter { it.key != key },
    )
}

/** Everything one ranking needs, read ahead of time: the ranking itself then only reads memory. */
private class Prepared(
    val policy: RowPolicy,
    val cands: List<Cand>,
    val filters: com.muthukumar.augur.engine.Filters,
    val apps: Map<String, AppEntry>,
    val shortcuts: Map<String, ShortcutEntry>,
    val labels: Map<String, String>,
    val places: Map<Long, String?>,
    val snapshot: ContextSnapshot,
    /** Slots that keep their place: each key's usual slot, or null when that is off. */
    val usual: Map<String, Int>?,
    val widgets: List<WidgetRank>,
    val tiles: List<TileSuggestion>,
    val mode: Mode?,
)

/**
 * Owns the prediction row: ranks it on return home ([RowGate]) and resolves candidates to apps and
 * shortcuts.
 */
@Singleton
class RowController @Inject constructor(
    private val predictor: Predictor,
    private val corrections: Corrections,
    private val widgetRanker: WidgetRanker,
    private val catalog: AppCatalog,
    private val sampler: ContextSampler,
    private val session: HomeSession,
    private val db: AugurDatabase,
    private val modes: ModeRepository,
    private val settings: SettingsStore,
    private val tileRanker: TileRanker,
    private val tileController: TileController,
    private val people: PeopleSource,
    @ApplicationContext context: Context,
    @AppScope private val scope: CoroutineScope,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val preparing = Mutex()
    private val power = context.getSystemService(PowerManager::class.java)

    /** The row app launched last from the row (step 5 idea 2: a quick return is a bounce). */
    private data class RowLaunch(val key: String, val slot: Int, val ts: Long)
    @Volatile private var lastRowLaunch: RowLaunch? = null
    /** The latest bounce (key, ts): only a second one in a row moves the app out of its slot. */
    @Volatile private var lastBounce: Pair<String, Long>? = null
    @Volatile private var bounceWrite: Job? = null
    /** Slots that keep their place: each key's usual slot, and the hour it was read. */
    @Volatile private var usual: Pair<Long, Map<String, Int>>? = null
    /** Home was in front when the screen went off: the next time it shows is after an unlock, whatever was opened before. */
    @Volatile private var leftLocked = false

    private val gate = RowGate(
        scope = scope,
        now = clock::millis,
        prepare = { runCatching { prepare() }.onFailure { android.util.Log.w("AugurRow", "prepare", it) }.getOrNull() },
        beforeRefine = { session.awaitIngest(INGEST_WAIT_MS) },
    )

    val row: StateFlow<LiveRow?> = gate.row

    /** The freshest ranking (context, grid, widget order); the visible slots are [row]'s. */
    fun latest(): LiveRow? = gate.latest

    /** Home went out of sight (`onStop`, which includes the screen turning off). */
    fun onHidden() {
        leftLocked = !power.isInteractive
        gate.onHidden()
    }

    /** A row app was tapped in [slot] (1-based, page two included). */
    fun launched(key: String, slot: Int) {
        lastRowLaunch = RowLaunch(key, slot, clock.millis())
    }

    /** Home is visible again. Call on the main thread from `onResume`, before the first frame. */
    fun onShown() {
        Trace.beginSection("Augur.rowSwap")
        try {
            val now = clock.millis()
            val b = lastRowLaunch?.takeIf { Bounce.isBounce(it.ts, now) }
            lastRowLaunch = null
            val ctx = gate.latest?.snapshot
            if (b != null && ctx != null) {
                // Written before the refinement reads the filters, so a repeat bounce is already counted.
                bounceWrite = scope.launch { runCatching { corrections.bounce(b.key, b.slot, ctx) } }
                android.util.Log.i("AugurBounce", "bounce ${b.key} slot ${b.slot} after ${now - b.ts} ms")
            }
            val again = b != null && lastBounce?.let { (key, ts) -> key == b.key && now - ts <= Bounce.REPEAT_MS } == true
            if (b != null) lastBounce = b.key to now
            gate.onShown(bounced = b?.key?.takeIf { again })
            leftLocked = false
        } finally {
            Trace.endSection()
        }
    }

    /** The first touch on home: from now on the row stays as it is until home is left. */
    fun onTouch() = gate.onTouch()

    /** A correction on [key]: its slot clears now; the rest of the row waits for the next return home. */
    fun clear(key: String) = gate.clear(key)

    /** Reads what a ranking needs, and returns the ranking for whenever it is called. */
    private suspend fun prepare(): (() -> LiveRow?)? = preparing.withLock {
        // Right after the process starts the catalog may still be loading: an empty row isn't a prediction.
        withTimeoutOrNull(CATALOG_WAIT_MS) { catalog.apps.first { it.isNotEmpty() } }
        val locked = leftLocked
        val log = db.logDao()
        predictor.refresh()
        val prev = if (locked) null else log.latestScreenOn()?.let { log.lastLaunchPkg(it.id) }
        val snapshot = sampler.snapshot(prev)
        val ctx = snapshot.toCtx()
        val stored = settings.data.first()
        val layout = HomeLayouts.of(stored)
        val policy = predictor.policy()
        val mode = modes.mode(snapshot.modeId)

        val apps = catalog.apps.value.distinctBy { it.pkg }
        // Docked apps are one tap away, so they aren't candidates: the mode's own dock while it applies.
        // Only the slots the layout shows: an app pinned past the dock's size isn't one tap away.
        val docked = mode?.dockPkgs?.takeIf { it.isNotEmpty() }?.take(layout.dockSlots)
            ?: db.homeDao().appMetaList().filter { (it.pinnedSlot ?: Int.MAX_VALUE) < layout.dockSlots }.sortedBy { it.pinnedSlot }.map { it.pkg }
        val shortcuts = shortcutCandidates() + personCandidates()
        bounceWrite?.join()
        val filters = corrections.filters(ctx)
        val places = db.placeDao().allPlaces().associate { it.id to it.name }
        val labels = apps.associate { it.pkg to it.label }
        val tiles = runCatching {
            tileController.refresh()
            tileRanker.strip(ctx, tileController.states.value, filters)
        }.onFailure { android.util.Log.w("AugurTiles", "strip", it) }.getOrDefault(emptyList())
            .mapNotNull { r -> TileModel.tileOf(r.cand.key)?.let(Tile::of)?.let { TileSuggestion(it, r, r.reason?.render({ k -> labels[k.substringBefore('/')] ?: k }, { id -> places[id] }, tile = true)) } }
        // Slots that keep their place (idea 5): behind its switch, never during an experiment.
        val sticky = stored.stickySlots && !stored.rowSizeLocked(snapshot.ts)

        val p = Prepared(
            policy = policy,
            cands = (apps.filter { it.pkg !in docked }.map { Cand(it.pkg) } + shortcuts.values.map { Cand(it.pkg, it.id) }).sortedBy { it.key },
            filters = filters,
            apps = apps.associateBy { it.pkg },
            shortcuts = shortcuts,
            labels = labels,
            places = places,
            snapshot = snapshot,
            usual = if (sticky) usualSlots(snapshot.ts, layout.rowSlots) else null,
            widgets = widgetRanker.rank(ctx, db.homeDao().widgetList()) { places[it] },
            tiles = tiles,
            mode = mode,
        );
        { rank(p) }
    }

    /** Ranks for this very moment: the time and place now, everything else as [p] read it. */
    private fun rank(p: Prepared): LiveRow? {
        val now = clock.millis()
        val snapshot = p.snapshot.copy(
            ts = now, hourOfWeek = HourOfWeek.of(now, zone), isWeekend = HourOfWeek.isWeekend(now, zone), placeId = sampler.place(now) ?: p.snapshot.placeId,
        )
        val ctx = snapshot.toCtx()
        val (ranked, ranker) = predictor.row(ctx, p.cands, p.policy, p.filters, previous = gate.row.value?.keys.orEmpty()) ?: return null
        val row = p.usual?.let { SlotAssigner.apply(ranker, it) } ?: ranker
        fun entry(r: Ranked): RowEntry? {
            val app = p.apps[r.cand.pkg] ?: return null
            val s = if (r.cand.shortcutId == null) null else p.shortcuts[r.cand.key] ?: return null
            return RowEntry(r, app, s, r.reason?.render({ p.labels[it.substringBefore('/')] ?: it }, { p.places[it] }))
        }
        return LiveRow(
            slots = row.slots.map { it?.let(::entry) },
            more = row.more.mapNotNull(::entry),
            top8 = ranked.filterNot { p.filters.removes(it.cand) }.take(8).mapNotNull(::entry),
            p = ranked.associate { it.cand.key to it.p },
            widgets = p.widgets,
            ctx = ctx,
            snapshot = snapshot,
            placeName = ctx.placeId?.let { p.places[it] },
            rankedBy = p.policy.rankedBy,
            mode = p.mode,
            tiles = p.tiles,
        )
    }

    /** People (idea 3) who are row candidates: opened through Augur at least once and used in the last 14 days. */
    private suspend fun personCandidates(): Map<String, ShortcutEntry> {
        val persons = runCatching { people.all() }.getOrDefault(emptyList())
        if (persons.isEmpty()) return emptyMap()
        val opened = db.logDao().frequentShortcuts(PERSON_MIN_LAUNCHES).map { "${it.pkg}/${it.shortcutId}" }.toSet()
        return people.recent(persons.filter { it.key in opened }).associate { it.key to it.shortcut }
    }

    /** The 0-based slot each key was opened from most over the last 8 weeks, read at most hourly. */
    private suspend fun usualSlots(now: Long, slots: Int): Map<String, Int> {
        val hour = now / HOUR_MS
        usual?.takeIf { it.first == hour }?.let { return it.second }
        val counts = db.logDao().slotCounts(now - USUAL_WINDOW_MS, slots).map { Triple(it.key, it.slot, it.n) }
        return SlotAssigner.usual(counts).also { usual = hour to it }
    }

    /** Shortcuts launched through Augur 3+ times that still exist, by `pkg/shortcutId`. */
    private suspend fun shortcutCandidates(): Map<String, ShortcutEntry> {
        val frequent = db.logDao().frequentShortcuts(SHORTCUT_MIN_LAUNCHES).map { "${it.pkg}/${it.shortcutId}" }.toSet()
        if (frequent.isEmpty()) return emptyMap()
        return catalog.shortcuts().filter { "${it.pkg}/${it.id}" in frequent }.associateBy { "${it.pkg}/${it.id}" }
    }

    companion object {
        const val INGEST_WAIT_MS = 400L
        const val CATALOG_WAIT_MS = 2_000L
        const val SHORTCUT_MIN_LAUNCHES = 3
        const val PERSON_MIN_LAUNCHES = 1
        const val HOUR_MS = 60 * 60 * 1000L
        const val USUAL_WINDOW_MS = 8L * 7 * 24 * HOUR_MS
    }
}

/**
 * Ranks the widgets in the stack (spec: Widgets). Candidates are the stack's widgets; their counts
 * come from widget feedback with weights tap 1.0, pin 2.0, dwell 0.3, swipe-away −0.5, through the
 * same L0/L2 machinery as apps. With no feedback yet, the stack keeps its own order.
 */
@Singleton
class WidgetRanker @Inject constructor(private val db: AugurDatabase, private val zone: ZoneId) {
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedAt = -1

    suspend fun rank(ctx: Ctx, stack: List<WidgetSlot>, placeName: (Long) -> String?): List<WidgetRank> {
        if (stack.isEmpty()) return emptyList()
        val e = engine()
        val order = stack.withIndex().associate { it.value.appWidgetId to it.index }
        val cands = stack.map { Cand(WIDGET_PKG, widgetId = it.appWidgetId) }
        val rungs = setOf(Rung.L0, Rung.L2) // no "previous app" for a widget
        val ranked = withContext(Dispatchers.Default) { e.rank(ctx.copy(prevPkg = null), cands, rungs) }
            .sortedWith(compareByDescending<Ranked> { it.p }.thenBy { order.getValue(it.cand.widgetId!!) })
        val pkgs = stack.associate { it.appWidgetId to (ComponentName.unflattenFromString(it.provider)?.packageName ?: it.provider) }
        return ranked.map { r ->
            val id = r.cand.widgetId!!
            WidgetRank(id, pkgs.getValue(id), r.p, r.reason?.render({ it }, placeName, widget = true))
        }
    }

    private suspend fun engine(): Engine = mutex.withLock {
        val n = db.logDao().feedbackCount()
        engine?.takeIf { n == loadedAt } ?: load().also { engine = it; loadedAt = n }
    }

    private suspend fun load(): Engine = withContext(Dispatchers.IO) {
        val counts = Counts()
        for (f in db.logDao().widgetFeedback()) {
            val w = WEIGHTS[f.kind] ?: continue
            val features = LaunchFeatures(
                hourOfWeek = HourOfWeek.of(f.ts, zone),
                isWeekend = HourOfWeek.isWeekend(f.ts, zone),
                placeId = f.placeId,
                motion = f.motion?.name ?: "UNKNOWN",
                headphones = f.headphones ?: false,
                charging = f.charging ?: false,
                prevPkg = null,
            )
            counts.apply("widget:${f.widgetId}", f.ts, features, w)
        }
        Engine(counts)
    }

    companion object {
        const val WIDGET_PKG = "__widget__"
        val WEIGHTS = mapOf(
            FeedbackKind.WIDGET_TAP to 1.0,
            FeedbackKind.WIDGET_PIN to 2.0,
            FeedbackKind.WIDGET_DWELL to 0.3,
            FeedbackKind.WIDGET_SWIPE to -0.5,
        )
    }
}

/**
 * Cold-start seeding (spec: onboarding): 30 days of usage stats become a head start for each app, the
 * most-used one worth [SCALE] opens and the others in proportion to their time in front. A seed fades
 * from the app's last use and counts only until the app has a launch of its own; replay never reads it.
 */
class ColdStartSeeder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AugurDatabase,
    private val catalog: AppCatalog,
    private val predictor: Predictor,
    private val clock: Clock,
) {
    suspend fun seed(): Int = withContext(Dispatchers.IO) {
        val now = clock.millis()
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val stats = runCatching { usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - THIRTY_DAYS_MS, now) }.getOrNull().orEmpty()
        val launchable = catalog.apps.value.map { it.pkg }.toSet()
        val fg = HashMap<String, Long>()
        val last = HashMap<String, Long>()
        for (s in stats) {
            if (s.packageName !in launchable || s.totalTimeInForeground <= 0) continue
            fg[s.packageName] = (fg[s.packageName] ?: 0L) + s.totalTimeInForeground
            last[s.packageName] = maxOf(last[s.packageName] ?: 0L, s.lastTimeUsed)
        }
        val max = fg.values.maxOrNull() ?: return@withContext 0
        val rows = fg.map { (pkg, t) -> UsageSeed(pkg, SCALE * t / max, last.getValue(pkg).coerceAtMost(now)) }
        db.seedDao().clear()
        db.seedDao().insert(rows)
        predictor.invalidate()
        rows.size
    }

    companion object {
        const val SCALE = 10.0
        const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000
    }
}
