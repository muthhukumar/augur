package com.muthukumar.augur.feature.search

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Process
import androidx.compose.ui.geometry.Rect
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.data.LaunchSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

internal fun app(label: String) = "test.${label.filter(Char::isLetterOrDigit).lowercase()}".let { pkg ->
    AppEntry(pkg, label, ComponentName(pkg, "$pkg.Main"), Process.myUserHandle(), 0)
}

internal fun shortcut(label: String, app: String, person: Boolean = false) = ShortcutEntry(
    "test.${app.lowercase()}", label.lowercase(), label, app, Process.myUserHandle(),
    ShortcutInfo.Builder(ApplicationProvider.getApplicationContext(), label).setShortLabel(label).setIntent(Intent(Intent.ACTION_VIEW)).build(), person,
)

internal fun contact(id: Long, name: String, number: String = "+91 98765 4321$id", photo: Uri? = null) = Contact(id, name, number, photo)

internal fun searchResults(
    query: String, apps: List<AppEntry>, shortcuts: List<ShortcutEntry>, p: (String) -> Double, tiles: List<Tile> = emptyList(),
): List<SearchResult.Named> = SearchIndex(apps, shortcuts, emptyList(), contactsAllowed = true, tiles = tiles, pages = emptyList()).named(query, p)

/** Home as search sees it; [did] keeps what search asked for. */
internal class FakeHost(
    apps: List<AppEntry> = emptyList(),
    private val shortcuts: List<ShortcutEntry> = emptyList(),
    private val people: List<ShortcutEntry> = emptyList(),
    private val contacts: List<Contact> = emptyList(),
    contactsAllowed: Boolean = true,
    waiting: Map<String, List<Note>> = emptyMap(),
    states: Map<Tile, TileState> = emptyMap(),
    private val lastOpened: Map<String, Long> = emptyMap(),
    private val handles: Boolean = true,
    private val picture: (key: String, px: Int) -> Bitmap? = { _, _ -> null },
    private val peopleReady: CompletableDeferred<Unit>? = null,
    private val answers: (query: String) -> Flow<List<Asked>> = { flowOf(emptyList()) },
    private val signs: (key: String, px: Int) -> Bitmap? = { _, _ -> null },
) : SearchHost {
    val did = ArrayList<String>()
    val started = ArrayList<Intent>()
    val askedFor = ArrayList<String>()

    override val apps = MutableStateFlow(apps)
    override val tileStates = MutableStateFlow(states)
    override val waiting = MutableStateFlow(waiting)
    override val contactsAllowed = MutableStateFlow(contactsAllowed)
    override fun likelihood(key: String) = 0.0
    override suspend fun lastOpened() = lastOpened
    override suspend fun shortcuts() = shortcuts
    override suspend fun people(): List<ShortcutEntry> {
        peopleReady?.await()
        return people
    }
    override suspend fun contacts() = contacts
    override fun askForContacts() { did += "ask" }
    override fun ask(query: String): Flow<List<Asked>> {
        askedFor += query
        return answers(query)
    }
    override fun open(app: AppEntry, find: Find) { did += "find ${app.label} ${find.id}" }
    override fun lookIn(app: AppEntry, query: String) { did += "lookIn ${app.label} $query" }
    override suspend fun icon(app: AppEntry, px: Int) = picture(app.label, px)
    override suspend fun sign(app: AppEntry, px: Int) = signs(app.label, px)
    override suspend fun icon(shortcut: ShortcutEntry, px: Int) = picture(shortcut.label, px)
    override suspend fun photo(contact: Contact): Bitmap? = null
    override fun open(app: AppEntry, source: LaunchSource, bounds: Rect?) { did += "open ${app.label} $source" }
    override fun open(shortcut: ShortcutEntry, bounds: Rect?) { did += "open ${shortcut.label}" }
    override fun use(tile: Tile) { did += "use $tile" }
    override fun start(intent: Intent): Boolean { started += intent; return handles }
    override fun hold(app: AppEntry, bounds: Rect?) { did += "hold ${app.label}" }
    override fun close() { did += "close" }
}
