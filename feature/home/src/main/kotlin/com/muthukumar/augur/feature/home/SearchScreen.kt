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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.launch

private sealed interface Result {
    val key: String
    val label: String
    val match: Match

    data class App(val app: AppEntry, override val match: Match) : Result {
        override val key get() = "a:" + app.key
        override val label get() = app.label
    }

    data class Shortcut(val s: ShortcutEntry, override val match: Match) : Result {
        override val key get() = "s:" + s.key
        override val label get() = s.label
    }
}

/**
 * Search: empty query shows the A–Z list (the only app list; the "Suggested" grid of ranks 1–8
 * arrives with predictions). Typed query ranks prefix > word-start > fuzzy over apps and
 * shortcuts; Enter launches the top result. Back, Home, or a pull down at the list top closes it.
 */
@Composable
fun SearchScreen(vm: HomeViewModel, apps: List<AppEntry>, launchOptions: LaunchOptions, onClose: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val shortcuts by produceState(emptyList<ShortcutEntry>()) { value = vm.shortcuts() }
    val results = remember(query, apps, shortcuts) {
        if (query.isBlank()) emptyList()
        else {
            val a = SearchMatcher.rank(apps, query, { it.label }).map { Result.App(it.first, it.second) }
            val s = SearchMatcher.rank(shortcuts, query, { it.label }).map { Result.Shortcut(it.first, it.second) }
            (a + s).sortedWith(compareBy<Result> { it.match.kind.ordinal }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        }
    }

    fun launch(r: Result, bounds: androidx.compose.ui.geometry.Rect?) {
        scope.launch {
            val ok = when (r) {
                is Result.App -> vm.launch(r.app, LaunchSource.SEARCH, null, launchOptions.rect(bounds), launchOptions.bundle(bounds))
                is Result.Shortcut -> vm.launch(r.s, launchOptions.rect(bounds), launchOptions.bundle(bounds))
            }
            if (!ok) haptics.reject()
            onClose()
        }
    }

    fun launchFromList(app: AppEntry, bounds: androidx.compose.ui.geometry.Rect?) {
        scope.launch {
            if (!vm.launch(app, LaunchSource.APP_LIST, null, launchOptions.rect(bounds), launchOptions.bundle(bounds))) haptics.reject()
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
    LaunchedEffect(query) { list.scrollToItem(0) }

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
                if (results.isEmpty()) {
                    item(key = "none") {
                        Text(
                            "No apps match “${query.trim()}”.",
                            style = Augur.type.footnote,
                            color = c.textTertiary,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                } else {
                    items(results, key = { it.key }) { r ->
                        ResultRow(r, top = r === results.first(), vm = vm, modifier = Modifier.animateItem(), onClick = { b -> launch(r, b) })
                    }
                }
            }
            if (query.isBlank() || results.isEmpty()) {
                item(key = "az-title") { Overline("All apps · A–Z", Modifier.padding(vertical = AugurSpace.space2)) }
                var letter: Char? = null
                for (app in apps) {
                    val first = app.label.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#'
                    if (first != letter) {
                        letter = first
                        item(key = "h:$first") {
                            Box(Modifier.height(28.dp), contentAlignment = Alignment.CenterStart) {
                                Text(first.toString(), style = Augur.type.footnote.copy(fontWeight = FontWeight(600)), color = c.textTertiary)
                            }
                        }
                    }
                    item(key = "az:" + app.key) { AzRow(app, vm) { b -> launchFromList(app, b) } }
                }
            }
        }
        SearchField(query, onChange = { query = it }, onGo = { results.firstOrNull()?.let { launch(it, null) } })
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
            if (query.isEmpty()) Text("Search apps and shortcuts", style = Augur.type.body, color = c.textTertiary)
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
private fun ResultRow(r: Result, top: Boolean, vm: HomeViewModel, modifier: Modifier, onClick: (androidx.compose.ui.geometry.Rect?) -> Unit) {
    val c = Augur.colors
    val bounds = rememberBounds()
    val shape = RoundedCornerShape(AugurRadius.radiusMd)
    val sub = when (r) {
        is Result.App -> when (r.match.kind) {
            MatchKind.PREFIX -> "App"
            MatchKind.WORD_START -> "App · word-start match"
            MatchKind.FUZZY -> "App · fuzzy match"
        }
        is Result.Shortcut -> "Shortcut · ${r.s.appLabel}"
    }
    Row(
        modifier
            .padding(vertical = 1.dp)
            .fillMaxWidth()
            .height(60.dp)
            .clip(shape)
            .background(if (top) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent, shape)
            .trackBounds(bounds)
            .pressable(pressedScale = 0.98f) { onClick(bounds.value) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (r) {
            is Result.App -> AppIcon(r.app.key, AugurSize.listIcon, null) { vm.icon(r.app, it) }
            is Result.Shortcut -> AppIcon(r.s.key, AugurSize.listIcon, null) { vm.icon(r.s, it) }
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

@Composable
private fun AzRow(app: AppEntry, vm: HomeViewModel, onClick: (androidx.compose.ui.geometry.Rect?) -> Unit) {
    val bounds = rememberBounds()
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(AugurRadius.radiusSm))
            .trackBounds(bounds)
            .pressable(pressedScale = 0.98f) { onClick(bounds.value) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AppIcon(app.key, 36.dp, null) { vm.icon(app, it) }
        Text(app.label, style = Augur.type.body, color = Augur.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun highlight(text: String, idx: List<Int>, strong: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    val set = idx.toSet()
    text.forEachIndexed { i, ch ->
        if (i in set) withStyle(SpanStyle(color = strong, fontWeight = FontWeight(600))) { append(ch) } else append(ch)
    }
}
