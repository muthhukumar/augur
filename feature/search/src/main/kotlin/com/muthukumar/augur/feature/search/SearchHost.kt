package com.muthukumar.augur.feature.search

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.data.LaunchSource
import kotlinx.coroutines.flow.StateFlow

/** What search needs from home, which owns launching, permissions and everything that is stored. */
interface SearchHost {
    /** A–Z. */
    val apps: StateFlow<List<AppEntry>>
    val tileStates: StateFlow<Map<Tile, TileState>>
    /** Notifications waiting, by package. */
    val waiting: StateFlow<Map<String, List<Note>>>

    /** How likely [key] (`pkg` or `pkg/shortcutId`) is right now, from the row's ranking; 0 when unknown. Breaks ties. */
    fun likelihood(key: String): Double

    /**
     * When each app was last opened, or, for one never opened, when it could first have been: the later
     * of its install and the start of the log. The host fills that in; the UI only sees one time per
     * package. An app missing from the map is not dusty.
     */
    suspend fun lastOpened(): Map<String, Long>

    suspend fun shortcuts(): List<ShortcutEntry>
    /** Up to 4 people you were in touch with lately, best first. */
    suspend fun people(): List<ShortcutEntry>
    /** Whether Augur may read the address book; [contacts] is empty until it may. */
    val contactsAllowed: StateFlow<Boolean>
    suspend fun contacts(): List<Contact>
    /** Asks Android for the address book; [contactsAllowed] changes when you answer. */
    fun askForContacts()

    suspend fun icon(app: AppEntry, px: Int): Bitmap?
    suspend fun icon(shortcut: ShortcutEntry, px: Int): Bitmap?
    suspend fun photo(contact: Contact): Bitmap?

    /** Opens [app], growing out of [bounds] (window pixels), and closes search. [source] is SEARCH or APP_LIST. */
    fun open(app: AppEntry, source: LaunchSource, bounds: Rect?)
    fun open(shortcut: ShortcutEntry, bounds: Rect?)
    /** Runs a built-in action. One that needs more (a timer's length) asks on home, so search closes. */
    fun use(tile: Tile)
    /** Starts [intent] and closes search; false when no app handles it. */
    fun start(intent: Intent): Boolean
    /** [app] was held: its card opens over search, at [bounds]. */
    fun hold(app: AppEntry, bounds: Rect?)
    fun close()
}
