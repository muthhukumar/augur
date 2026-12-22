package com.muthukumar.augur.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.Overline
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface SearchResult {
    val key: String
    val label: String
    val match: Match
    /** Blended p, for ties. */
    val p: Double

    data class App(val app: AppEntry, override val match: Match, override val p: Double = 0.0) : SearchResult {
        override val key get() = "a:" + app.key
        override val label get() = app.label
    }

    data class Shortcut(val s: ShortcutEntry, override val match: Match, override val p: Double = 0.0) : SearchResult {
        override val key get() = "s:" + s.key
        override val label get() = s.label
    }

    /** A built-in action (launcher step 4), matched by name or keyword ("torch" finds Flashlight). */
    data class Action(val tile: com.muthukumar.augur.core.context.Tile, override val match: Match, override val p: Double = 0.0) : SearchResult {
        override val key get() = "t:" + tile.id
        override val label get() = tile.label
    }
}

/**
 * Search: empty query shows ranks 1–8 for this moment as a grid ("Suggested"; focus-tagged apps
 * are left out during focus hours), then the A–Z list (the only app list). Typed query ranks
 * prefix > word-start > fuzzy over apps and shortcuts, ties broken by blended p; Enter launches
 * the top result. Back, Home, or a pull down at the list top closes it.
 */
@Composable
fun SearchScreen(vm: HomeViewModel, apps: List<AppEntry>, launchOptions: LaunchOptions, onTile: (com.muthukumar.augur.core.context.Tile) -> Unit, onClose: () -> Unit) {
    val shortcuts by produceState(emptyList<ShortcutEntry>()) { value = vm.shortcuts() }
    val suggested = remember { vm.suggested() } // read once: the grid doesn't change while search is open
    val people by produceState(emptyList<ShortcutEntry>()) { value = vm.people().also(vm::peopleShown) }
    val hiddenList = vm.tileSettings.collectAsState().value.hiddenList
    // Stable lists: a new instance would make SearchContent rebuild its folded search index.
    val hidden = remember(hiddenList) { hiddenList.toSet() }
    val tiles = remember(hidden) { com.muthukumar.augur.core.context.Tile.entries.filter { it.id !in hidden } }
    LaunchedEffect(Unit) { vm.zeroQueryShown() }
    SearchContent(
        apps = apps,
        shortcuts = shortcuts,
        suggested = suggested,
        people = people,
        tiles = tiles,
        p = { vm.p(it) },
        icons = object : SearchIcons {
            override suspend fun app(a: AppEntry, px: Int) = vm.icon(a, px)
            override suspend fun shortcut(s: ShortcutEntry, px: Int) = vm.icon(s, px)
        },
        launcher = object : SearchLauncher {
            override suspend fun app(a: AppEntry, source: LaunchSource, slot: Int?, bounds: androidx.compose.ui.geometry.Rect?) =
                vm.launch(a, source, slot, launchOptions.rect(bounds), launchOptions.bundle(bounds))
            override suspend fun shortcut(s: ShortcutEntry, bounds: androidx.compose.ui.geometry.Rect?) =
                vm.launch(s, launchOptions.rect(bounds), launchOptions.bundle(bounds))
            override suspend fun suggested(e: RowEntry, rank: Int, bounds: androidx.compose.ui.geometry.Rect?) =
                vm.launch(e, LaunchSource.SEARCH, rank, launchOptions.rect(bounds), launchOptions.bundle(bounds))
            override fun tile(t: com.muthukumar.augur.core.context.Tile) = onTile(t)
        },
        onClose = onClose,
    )
}

/** A finished search and the query it was for. */
private data class SearchFound(val query: String, val results: List<SearchResult>)

interface SearchIcons {
    suspend fun app(a: AppEntry, px: Int): android.graphics.Bitmap?
    suspend fun shortcut(s: ShortcutEntry, px: Int): android.graphics.Bitmap?
}

interface SearchLauncher {
    suspend fun app(a: AppEntry, source: LaunchSource, slot: Int?, bounds: androidx.compose.ui.geometry.Rect?): Boolean
    suspend fun shortcut(s: ShortcutEntry, bounds: androidx.compose.ui.geometry.Rect?): Boolean
    suspend fun suggested(e: RowEntry, rank: Int, bounds: androidx.compose.ui.geometry.Rect?): Boolean
    /** Closes search and runs [t] (outlives search, which may open the tile's own sheet). */
    fun tile(t: com.muthukumar.augur.core.context.Tile) = Unit
}

/**
 * Search inputs with their labels and action keywords folded once, so each query only runs the
 * match and sort. Pure CPU over immutable inputs: build and query it off the main thread.
 */
internal class SearchIndex(
    apps: List<AppEntry>,
    shortcuts: List<ShortcutEntry>,
    tiles: List<com.muthukumar.augur.core.context.Tile> = emptyList(),
) {
    private val apps = SearchMatcher.prepareAll(apps) { it.label }
    private val shortcuts = SearchMatcher.prepareAll(shortcuts) { it.label }
    private val tiles = tiles.map { it to SearchMatcher.prepareAction(it.label, it.keywords) }

    /** Typed-query order (spec): match kind, then blended p, then label A–Z. */
    fun results(query: String, p: (String) -> Double): List<SearchResult> {
        val q = SearchMatcher.foldQuery(query)
        if (q.isEmpty()) return emptyList()
        val a = apps.mapNotNull { (app, prepared) ->
            SearchMatcher.matchPrepared(prepared, q)?.let { SearchResult.App(app, it, p(app.pkg)) }
        }
        val s = shortcuts.mapNotNull { (shortcut, prepared) ->
            SearchMatcher.matchPrepared(prepared, q)?.let { SearchResult.Shortcut(shortcut, it, p("${shortcut.pkg}/${shortcut.id}")) }
        }
        val t = tiles.mapNotNull { (tile, prepared) ->
            SearchMatcher.matchAction(prepared, q)?.let { SearchResult.Action(tile, it) }
        }
        return (a + s + t).sortedWith(
            compareBy<SearchResult> { it.match.kind.ordinal }.thenByDescending { it.p }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
        )
    }
}

/** Typed-query order (spec): match kind, then blended p, then label A–Z. */
internal fun searchResults(
    query: String,
    apps: List<AppEntry>,
    shortcuts: List<ShortcutEntry>,
    p: (String) -> Double,
    tiles: List<com.muthukumar.augur.core.context.Tile> = emptyList(),
): List<SearchResult> = SearchIndex(apps, shortcuts, tiles).results(query, p)

/** The search screen's content, free of the view model so UI tests can drive it. */
@Composable
fun SearchContent(
    apps: List<AppEntry>,
    shortcuts: List<ShortcutEntry>,
    suggested: List<RowEntry>,
    p: (String) -> Double,
    icons: SearchIcons,
    launcher: SearchLauncher,
    onClose: () -> Unit,
    tiles: List<com.muthukumar.augur.core.context.Tile> = emptyList(),
    people: List<ShortcutEntry> = emptyList(),
) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val pNow by rememberUpdatedState(p)
    // Fold labels and keywords once for this set of inputs, off the main thread.
    val index by produceState<SearchIndex?>(null, apps, shortcuts, tiles) {
        value = withContext(Dispatchers.Default) { SearchIndex(apps, shortcuts, tiles) }
    }
    // The last finished search. A keystroke only changes [query]; the background search fills
    // this in, and its previous run is cancelled if the query changed again.
    var found by remember { mutableStateOf(SearchFound("", emptyList())) }
    LaunchedEffect(query, index) {
        if (query.isBlank()) {
            found = SearchFound("", emptyList())
            return@LaunchedEffect
        }
        val idx = index ?: return@LaunchedEffect
        val q = query
        val pCurrent = pNow
        val out = withContext(Dispatchers.Default) { idx.results(q, pCurrent) }
        found = SearchFound(q, out)
    }
    val settled = found.query == query
    // While the background search for the new query is in flight the previous results stay up
    // (a frame at most) rather than flashing the list empty.
    val results = found.results

    fun openResult(r: SearchResult, bounds: androidx.compose.ui.geometry.Rect?) {
        // An action may open its own sheet (timer, brightness): the launcher closes search and runs it.
        if (r is SearchResult.Action) {
            launcher.tile(r.tile)
            return
        }
        scope.launch {
            val ok = when (r) {
                is SearchResult.App -> launcher.app(r.app, LaunchSource.SEARCH, null, bounds)
                is SearchResult.Shortcut -> launcher.shortcut(r.s, bounds)
                is SearchResult.Action -> true
            }
            if (!ok) haptics.reject()
            onClose()
        }
    }

    // Enter launches the top result for the query as it is now, not a stale one still on screen
    // while the background search catches up.
    fun go() {
        val q = query
        if (q.isBlank()) return
        if (found.query == q) {
            found.results.firstOrNull()?.let { openResult(it, null) }
            return
        }
        val idx = index ?: return
        val pCurrent = pNow
        scope.launch {
            val top = withContext(Dispatchers.Default) { idx.results(q, pCurrent).firstOrNull() }
            if (top != null) openResult(top, null)
        }
    }

    fun launchFromList(app: AppEntry, bounds: androidx.compose.ui.geometry.Rect?) {
        scope.launch {
            if (!launcher.app(app, LaunchSource.APP_LIST, null, bounds)) haptics.reject()
            onClose()
        }
    }

    fun launchSuggested(e: RowEntry, rank: Int, bounds: androidx.compose.ui.geometry.Rect?) {
        scope.launch {
            if (!launcher.suggested(e, rank, bounds)) haptics.reject()
            onClose()
        }
    }

    BackHandler(onBack = onClose)

    // Pull down at the top of the list closes search.
    val density = LocalDensity.current
    val closeAt = with(density) { 96.dp.toPx() }
    val pull = remember {
        object : NestedScrollConnection {
            var total = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) {
                    total += available.y
                    if (total > closeAt) {
                        total = 0f
                        onClose()
                    }
                } else if (consumed.y < 0) {
                    total = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                total = 0f
                return Velocity.Zero
            }
        }
    }

    val list = rememberLazyListState()
    // Scroll on both query changes and finished results: scrolling only on [query] ran before the
    // background search landed, so LazyColumn stayed anchored to the previous top item's key and
    // scrolled newly inserted matches above it out of view.
    LaunchedEffect(query, found) { list.scrollToItem(0) }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.canvas)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.ime)),
    ) {
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(pull),
            contentPadding = PaddingValues(horizontal = AugurSize.gutter, vertical = AugurSpace.space2),
        ) {
            if (query.isNotBlank()) {
                when {
                    results.isNotEmpty() -> items(results, key = { it.key }) { r ->
                        ResultRow(r, top = r === results.first(), icons = icons, modifier = Modifier.animateItem(), onClick = { b -> openResult(r, b) })
                    }
                    // The background search for this query hasn't finished yet: don't claim
                    // "Nothing matches" for a query that hasn't been searched.
                    !settled -> Unit
                    else -> item(key = "none") {
                        Text(
                            "Nothing matches “${query.trim()}”.",
                            style = Augur.type.footnote,
                            color = c.textTertiary,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
            if (query.isBlank() && suggested.isNotEmpty()) {
                item(key = "sg-title") { Overline("Suggested", Modifier.padding(vertical = AugurSpace.space2)) }
                suggested.chunked(4).forEachIndexed { r, line ->
                    item(key = "sg:$r") {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                            line.forEachIndexed { i, e ->
                                SuggestedCell(e, icons, Modifier.weight(1f)) { b -> launchSuggested(e, r * 4 + i + 1, b) }
                            }
                            repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (query.isBlank() && people.isNotEmpty()) {
                item(key = "pp-title") { Overline("People", Modifier.padding(vertical = AugurSpace.space2)) }
                item(key = "pp") {
                    PeopleLine(people, icon = { s, px -> icons.shortcut(s, px) }, appIcon = { s, px -> apps.firstOrNull { it.pkg == s.pkg }?.let { icons.app(it, px) } }) { s, b ->
                        scope.launch {
                            if (!launcher.shortcut(s, b)) haptics.reject()
                            onClose()
                        }
                    }
                }
            }
            if (query.isBlank() || (settled && results.isEmpty())) {
                item(key = "az-title") { Overline("All apps · A–Z", Modifier.padding(vertical = AugurSpace.space2)) }
                // One header per letter. The collator puts "Éclair" between "Earth" and "Email", so
                // accents fold into their letter, and a letter that comes back never repeats its
                // header (a repeated key crashed the list).
                val headed = HashSet<Char>()
                for (app in apps) {
                    val first = azLetter(app.label)
                    if (headed.add(first)) {
                        item(key = "h:$first") {
                            Box(Modifier.height(28.dp), contentAlignment = Alignment.CenterStart) {
                                Text(first.toString(), style = Augur.type.footnote.copy(fontWeight = FontWeight(600)), color = c.textTertiary)
                            }
                        }
                    }
                    item(key = "az:" + app.key) { AzRow(app, icons) { b -> launchFromList(app, b) } }
                }
            }
        }
        SearchField(
            query,
            onChange = {
                query = it
                if (it.isBlank()) found = SearchFound("", emptyList())
            },
            onGo = { go() },
        )
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, onGo: () -> Unit) {
    val c = Augur.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    Row(
        Modifier
            .padding(horizontal = AugurSize.gutter, vertical = AugurSpace.space2)
            .fillMaxWidth()
            .height(AugurSize.searchHeight)
            .clip(shape)
            .background(c.surface, shape)
            .border(1.dp, c.lineStrong, shape)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Glyph(AugurGlyphs.search)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search apps, shortcuts and actions", style = Augur.type.body, color = c.textTertiary)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = Augur.type.bodyStrong.copy(color = c.text),
                cursorBrush = SolidColor(c.focusRing),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onGo = { onGo() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (query.isNotEmpty()) {
            Box(Modifier.size(AugurSize.touchMin).pressable { onChange("") }, contentAlignment = Alignment.Center) {
                Glyph(AugurGlyphs.x, 18.dp)
            }
        }
    }
}

@Composable
private fun ResultRow(r: SearchResult, top: Boolean, icons: SearchIcons, modifier: Modifier, onClick: (androidx.compose.ui.geometry.Rect?) -> Unit) {
    val c = Augur.colors
    val bounds = rememberBounds()
    val shape = RoundedCornerShape(AugurRadius.radiusMd)
    val sub = when (r) {
        is SearchResult.App -> when (r.match.kind) {
            MatchKind.PREFIX -> "App"
            MatchKind.WORD_START -> "App · word-start match"
            MatchKind.FUZZY -> "App · fuzzy match"
        }
        is SearchResult.Shortcut -> "Shortcut · ${r.s.appLabel}"
        is SearchResult.Action -> "Action"
    }
    Row(
        modifier
            .padding(vertical = 1.dp)
            .fillMaxWidth()
            .height(60.dp)
            .clip(shape)
            .background(if (top) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent, shape)
            .trackBounds(bounds)
            .let { m -> if (r is SearchResult.App) m.dragToDock(r.app, null, pressedScale = 0.98f) { onClick(bounds.value) } else m.pressable(pressedScale = 0.98f) { onClick(bounds.value) } }
            .testTag("result:${r.label}")
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (r) {
            is SearchResult.App -> AppIcon(r.app.key, AugurSize.listIcon, null) { icons.app(r.app, it) }
            is SearchResult.Shortcut -> AppIcon(r.s.key, AugurSize.listIcon, null) { icons.shortcut(r.s, it) }
            is SearchResult.Action -> Box(Modifier.size(AugurSize.listIcon).clip(CircleShape).background(if (top) c.raised else c.accentSoft), contentAlignment = Alignment.Center) {
                Glyph(tileGlyph(r.tile), AugurSize.iconMd, c.accent)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(highlight(r.label, r.match.indices, c.text), style = Augur.type.body, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textTertiary)
        }
        if (top) {
            Text(
                "↵ Enter",
                style = Augur.type.caption.copy(fontFamily = Augur.type.mono.fontFamily),
                color = c.textSecondary,
                modifier = Modifier.border(1.dp, c.lineStrong, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** The A–Z list's icon size (home loads these ahead of time). */
internal val AZ_ICON = 36.dp

@Composable
private fun AzRow(app: AppEntry, icons: SearchIcons, onClick: (androidx.compose.ui.geometry.Rect?) -> Unit) {
    val bounds = rememberBounds()
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(AugurRadius.radiusSm))
            .trackBounds(bounds)
            .dragToDock(app, null, pressedScale = 0.98f, bounds = bounds) { onClick(bounds.value) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AppIcon(app.key, AZ_ICON, null) { icons.app(app, it) }
        Text(app.label, style = Augur.type.body, color = Augur.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One cell of the zero-query grid: 48 dp icon (badged for a shortcut) and a 12 sp label, 84 dp tall. */
@Composable
private fun SuggestedCell(e: RowEntry, icons: SearchIcons, modifier: Modifier, onClick: (androidx.compose.ui.geometry.Rect?) -> Unit) {
    val bounds = rememberBounds()
    val actions = remember(icons) {
        object : RowActions {
            override suspend fun appIcon(app: AppEntry, px: Int) = icons.app(app, px)
            override suspend fun entryIcon(e: RowEntry, px: Int) = e.shortcut?.let { icons.shortcut(it, px) } ?: icons.app(e.app, px)
            override fun open(e: RowEntry, bounds: androidx.compose.ui.geometry.Rect?) = Unit
            override fun menu(e: RowEntry) = Unit
        }
    }
    Column(
        modifier
            .height(84.dp)
            .clip(RoundedCornerShape(AugurRadius.radiusSm))
            .trackBounds(bounds)
            .dragToDock(e.app, e, bounds = bounds) { onClick(bounds.value) }
            .semantics { contentDescription = "${e.label}, suggested" }
            .testTag("suggested:${e.key}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        PredictedIcon(e, 48.dp, actions)
        Text(
            e.label,
            style = Augur.type.caption,
            color = Augur.colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).widthIn(max = 90.dp),
        )
    }
}

private fun highlight(text: String, idx: List<Int>, strong: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    val set = idx.toSet()
    text.forEachIndexed { i, ch ->
        if (i in set) withStyle(SpanStyle(color = strong, fontWeight = FontWeight(600))) { append(ch) } else append(ch)
    }
}

/**
 * Tap opens; hold and drag carries the app out of search onto the dock (search fades while it is
 * dragged). Without a drag target (tests, previews) it is a plain tap.
 */
@Composable
private fun Modifier.dragToDock(app: AppEntry, entry: RowEntry?, pressedScale: Float = 0.94f, bounds: Bounds? = null, onClick: () -> Unit): Modifier {
    val drag = LocalDockDrag.current ?: return pressable(pressedScale = pressedScale, onClick = onClick)
    val haptics = com.muthukumar.augur.core.design.rememberAugurHaptics()
    val peek = LocalPeek.current
    return holdToDrag(
        onTap = onClick,
        onHold = { peek?.start(app, entry, bounds?.value) },
        onHoldStart = { haptics.longPress(); peek?.start(app, entry, bounds?.value) },
        onDragStart = { at -> peek?.cancel(); drag.start(DragItem(app, entry, fromSearch = true), at) },
        onDrag = { drag.move(it) },
        onDrop = { drag.onDrop() },
        onCancel = { drag.cancel() },
        pressedScale = pressedScale,
    )
}

/** The A–Z header an app sorts under: its first letter without accents, upper case; '#' for anything else. */
internal fun azLetter(label: String): Char {
    val c = label.trimStart().firstOrNull() ?: return '#'
    val base = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).firstOrNull() ?: c
    return base.uppercaseChar().takeIf { it.isLetter() } ?: '#'
}
