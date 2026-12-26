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
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A finished search, and what it was for. */
private class Found(val query: String, val index: SearchIndex, val results: List<SearchResult>)

/** What stands on the page, and whether it says that nothing matches. */
private class Stood { var results: List<SearchResult>? = null; var nothing = false }

/**
 * Search or do. The field sits above the keyboard and everything else is one page, the [Sift]: all his apps, of which
 * what matches comes down to the field. The best result is always right above it, closest to the thumb, and Return does
 * that one. The page draws no ground of its own: home puts the dimmed wallpaper behind it.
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
    var found by remember { mutableStateOf<Found?>(null) }
    var answers by remember { mutableStateOf<Answers?>(null) }
    // The last search stays up (a frame at most) while the one for a new letter runs.
    LaunchedEffect(query, index, now) {
        val searched = index ?: return@LaunchedEffect
        if (query.isBlank()) { found = null; return@LaunchedEffect }
        val results = withContext(Dispatchers.Default) { searched.results(query, now, host::likelihood) }
        found = Found(query, searched, results)
    }

    // His own apps are there by the time he has typed something, so they answer sooner.
    LaunchedEffect(host) { host.wake() }

    // A new letter cancels the old question; his own apps are asked after the last one.
    LaunchedEffect(text) {
        var last = answers?.takeIf { text.isNotEmpty() && it.suits(text) }
        answers = last
        if (text.isEmpty()) return@LaunchedEffect
        delay(ASK_DELAY_MS)
        var spoke = false
        host.ask(text).collect { apps ->
            spoke = true
            last = Answers.of(text, apps, last)
            answers = last
        }
        if (!spoke) answers = Answers.of(text, emptyList(), null)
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
        fun merged(base: List<SearchResult>) = answers?.takeIf { it.suits(trimmed) }?.let { base.withAsked(it.apps, it.order, trimmed) } ?: base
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

    val actNow by rememberUpdatedState<(SearchResult, Rect?) -> Unit>(::act)
    val touch = remember(host) {
        SiftTouch(
            app = { app, bounds -> host.open(app, LaunchSource.APP_LIST, bounds) },
            person = host::open,
            tile = { haptics.confirm(); host.use(it) },
            act = { result, bounds -> actNow(result, bounds) },
            reach = { how, number -> start(how.intent(number)) },
            hold = host::hold,
        )
    }

    BackBeforeKeyboard(enabled = open && !covered, onClose)
    val icons = remember(host) { SearchIcons(host::icon, host::icon, host::photo) }
    val said = answers?.takeIf { it.suits(text) }
    val fresh = remember(found, said, text) {
        val f = found?.takeIf { text.isNotEmpty() } ?: return@remember null // nothing typed, or nothing looked up yet: all apps stay
        said?.let { f.results.withAsked(it.apps, it.order, text) } ?: f.results
    }
    // One of his apps may still have it. Until it says so the page stays as it is, for a moment, instead of changing twice.
    val bare = fresh?.bare == true
    val settled = said != null && said.settled && said.query == text
    var patient by remember(text) { mutableStateOf(true) }
    LaunchedEffect(text) { delay(PATIENCE_MS); patient = false }
    val stood = remember { Stood() }
    val waits = bare && !settled && patient && stood.results?.bare != true
    val shown = if (waits) stood.results else fresh
    val nothing = bare && !waits && !fresh.isNullOrEmpty() && (settled || stood.nothing)
    SideEffect { stood.results = shown; stood.nothing = nothing }
    val pull = rememberPullToClose(onClose)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(Modifier.weight(1f).fillMaxWidth().nestedScroll(pull)) {
                Sift(text, shown, nothing, apps, people, tiles, waiting, lastOpened, now.toInstant().toEpochMilli(), icons, copied, topIcon, touch)
            }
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
/** How long after a letter the page waits for an app that may have what nothing here matches. */
private const val PATIENCE_MS = 400L
private const val NO_APP_HUE = 25f
