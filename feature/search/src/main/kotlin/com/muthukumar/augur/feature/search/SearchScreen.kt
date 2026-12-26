package com.muthukumar.augur.feature.search

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Icons
import dev.tint.NoticeHost
import dev.tint.NoticeState
import java.math.BigDecimal
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A finished search, and what it was for. */
private class Found(val query: String, val index: SearchIndex, val results: List<SearchResult>)

/** What search asked his own apps, for which text, and the order they answered with finds. */
private class AskedNow(val query: String, val apps: List<Asked>, val order: List<String>)

/**
 * Search or do. The field sits above the keyboard and what is found stacks up from it, the best one always right
 * above it: closest to the thumb, and it stays put while the rest changes. Return does that one. With nothing typed: people and
 * every app A–Z. Between that and the field is the [Shelf]: what Augur can do, or the apps it asks. The page draws no
 * ground of its own: home puts the dimmed wallpaper behind it.
 * [open] is false while the page leaves; [covered] while something else is over it and takes Back.
 */
@Composable
fun SearchScreen(host: SearchHost, open: Boolean = true, covered: Boolean = false, onClose: () -> Unit = host::close) {
    val apps by host.apps.collectAsStateWithLifecycle()
    val tiles by host.tileStates.collectAsStateWithLifecycle()
    val waiting by host.waiting.collectAsStateWithLifecycle()
    val contactsAllowed by host.contactsAllowed.collectAsStateWithLifecycle()
    val people by produceState<List<ShortcutEntry>?>(null, host) { value = host.people() }
    val shortcuts by produceState<List<ShortcutEntry>?>(null, host) { value = host.shortcuts() }
    val lastOpened by produceState<Map<String, Long>?>(null, host) { value = host.lastOpened() }
    val contacts by produceState<List<Contact>?>(null, host, contactsAllowed) {
        value = null
        value = if (contactsAllowed) host.contacts() else emptyList()
    }
    val index by produceState<SearchIndex?>(null, apps, people, shortcuts, contacts, contactsAllowed) {
        value = withContext(Dispatchers.Default) {
            SearchIndex(
                apps, (people.orEmpty() + shortcuts.orEmpty()).distinctBy { it.key }, contacts.orEmpty(), contactsAllowed,
                complete = people != null && shortcuts != null && contacts != null,
            )
        }
    }
    val now by produceState(ZonedDateTime.now()) {
        while (true) {
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
            value = ZonedDateTime.now()
        }
    }

    val field = rememberTextFieldState()
    val query = field.text.toString()
    val text = query.trim()
    val list = rememberLazyListState()
    var found by remember { mutableStateOf<Found?>(null) }
    var askedNow by remember { mutableStateOf<AskedNow?>(null) }
    // The last search stays up (a frame at most) while the one for a new letter runs.
    LaunchedEffect(query, index, now) {
        val searched = index ?: return@LaunchedEffect
        if (query.isBlank()) { found = null; return@LaunchedEffect }
        val results = withContext(Dispatchers.Default) { searched.results(query, now, host::likelihood) }
        val changed = found?.query != query || found?.index !== searched
        found = Found(query, searched, results)
        // The list would hold on to the row that was first; the best one belongs by the field.
        if (changed) list.requestScrollToItem(0)
    }

    // A new letter cancels the old question; his own apps are asked after the last one.
    LaunchedEffect(text) {
        if (text.isEmpty()) { askedNow = null; return@LaunchedEffect }
        delay(ASK_DELAY_MS)
        var spoke = false
        host.ask(text).collectLatest { apps ->
            spoke = true
            val order = askedNow?.takeIf { it.query == text }?.order.orEmpty()
                .filter { key -> apps.any { it.app.key == key && !it.finds.isNullOrEmpty() } }
                .toMutableList()
            for (a in apps) if (!a.finds.isNullOrEmpty() && a.app.key !in order) order += a.app.key
            // What was first until now may not be any more, and the list would hold on to it. Unless he is further down.
            val atTop = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
            askedNow = AskedNow(text, apps, order)
            if (atTop) list.requestScrollToItem(0)
        }
        if (!spoke) askedNow = AskedNow(text, emptyList(), emptyList())
    }

    val context = LocalContext.current
    val haptics = rememberAugurHaptics()
    val notices = remember { NoticeState() }
    val scope = rememberCoroutineScope()
    var copied by remember(query) { mutableStateOf<BigDecimal?>(null) }
    val topIcon = remember { Bounds() }

    fun start(intent: Intent) {
        if (host.start(intent)) return
        haptics.reject()
        notices.show("No app can do this", hue = NO_APP_HUE, icon = Icons.Warn)
    }

    fun act(ask: Ask.Ready) = when (ask) {
        is Ask.Alarm -> start(ask.intent())
        is Ask.Timer -> start(ask.intent())
        is Ask.Number -> start(ask.how.intent(ask.number))
        is Ask.Sum -> {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Result", ask.value.toPlainString()))
            copied = ask.value
            haptics.confirm()
        }
    }

    fun act(result: SearchResult, bounds: Rect?) = when (result) {
        is SearchResult.App -> host.open(result.app, LaunchSource.SEARCH, bounds)
        is SearchResult.Shortcut -> host.open(result.shortcut, bounds)
        is SearchResult.Action -> { haptics.confirm(); host.use(result.tile) }
        is SearchResult.Page -> start(Intent(result.page.action))
        is SearchResult.Person -> start(result.how.intent(result.contact.number))
        is SearchResult.Do -> act(result.ask)
        is SearchResult.Draft -> Unit
        is SearchResult.Found -> host.open(result.app, result.find)
        is SearchResult.Locked -> host.lookIn(result.app, result.query)
        is SearchResult.AllowContacts -> host.askForContacts()
        is SearchResult.Web -> start(result.intent())
        is SearchResult.Store -> start(result.intent())
    }

    // Return does the best result for the text as it is now, not for what is still on screen.
    fun go() {
        val typed = field.text.toString()
        if (typed.isBlank()) return
        val trimmed = typed.trim()
        fun merged(base: List<SearchResult>): List<SearchResult> {
            val asking = askedNow?.takeIf { it.query == trimmed } ?: return base
            return base.withAsked(asking.apps, asking.order, trimmed)
        }
        val shown = found
        if (shown != null && shown.query == typed && shown.index === index) {
            merged(shown.results).firstOrNull()?.let { act(it, topIcon.now()) }
            return
        }
        scope.launch {
            val top = snapshotFlow { index }.filterNotNull().mapNotNull {
                val base = withContext(Dispatchers.Default) { it.results(typed, ZonedDateTime.now(), host::likelihood) }
                merged(base).firstOrNull()
            }.first()
            act(top, null)
        }
    }

    BackBeforeKeyboard(enabled = open && !covered, onClose)
    val icons = remember(host) { SearchIcons(host::icon, host::icon, host::photo) }
    val asking = askedNow?.takeIf { it.query == text }
    val shownResults = remember(found, asking, text) {
        val f = found ?: return@remember emptyList<SearchResult>()
        if (asking != null && f.query.trim() == text) f.results.withAsked(asking.apps, asking.order, text) else f.results
    }
    val shownLines = remember(shownResults) { lines(shownResults) }
    val pull = rememberPullToClose(onClose)

    fun tapAsked(asked: Asked, bounds: Bounds) {
        val app = asked.app
        when {
            asked.locked -> host.lookIn(app, text)
            asked.finds.isNullOrEmpty() -> host.open(app, LaunchSource.SEARCH, bounds.now())
            else -> {
                val at = shownLines.indexOfFirst { it is Line.One && it.result is SearchResult.Found && it.result.app.key == app.key }
                if (at >= 0) list.requestScrollToItem(at)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(Modifier.weight(1f).fillMaxWidth().nestedScroll(pull)) {
                if (query.isBlank()) {
                    Browse(
                        apps, people, waiting, lastOpened, now.toInstant().toEpochMilli(), icons,
                        onApp = { app, bounds -> host.open(app, LaunchSource.APP_LIST, bounds) },
                        onHold = host::hold,
                        onPerson = host::open,
                    )
                } else found?.let { f ->
                    Results(
                        f.query.trim(), shownLines, late = asking != null, list, tiles, waiting, icons, copied, topIcon,
                        onAct = ::act,
                        onReach = { how, number -> start(how.intent(number)) },
                        onHold = host::hold,
                    )
                }
            }
            Shelf(typing = query.isNotBlank(), askedNow?.apps, tiles, icons, onTile = { haptics.confirm(); host.use(it) }, onAsked = ::tapAsked)
            SearchField(field, open, onGo = ::go, onClear = { field.clearText() })
        }
        NoticeHost(notices)
    }
}

/** Whoever scrolls wants to see more of the list: the keyboard gives its room to it. A tap on the field brings it back. */
@Composable
internal fun HideKeyboardOnDrag(source: InteractionSource) {
    val keyboard = LocalSoftwareKeyboardController.current
    val dragged by source.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) keyboard?.hide() }
}

/** Android gives Back to the keyboard first, so closing search took two. This asks before the keyboard does. */
@Composable
private fun BackBeforeKeyboard(enabled: Boolean, onBack: () -> Unit) {
    val back by rememberUpdatedState(onBack)
    val view = LocalView.current
    if (enabled) DisposableEffect(view) {
        val dispatcher = view.findOnBackInvokedDispatcher()
        val callback = OnBackInvokedCallback { back() }
        dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        onDispose { dispatcher?.unregisterOnBackInvokedCallback(callback) }
    }
}

private const val MINUTE_MS = 60_000L
private const val ASK_DELAY_MS = 120L
private const val NO_APP_HUE = 25f
