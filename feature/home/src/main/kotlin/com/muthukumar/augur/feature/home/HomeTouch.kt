package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Rect
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Friend
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileSuggestion
import com.muthukumar.augur.core.data.HomeZone

/** What is being held, and where it is in the window: its card or menu grows out of there. */
sealed interface Held {
    val at: Rect?

    /** An app: from the row ([entry]), the dock ([slot]), or search. */
    data class App(val app: AppEntry, override val at: Rect?, val entry: RowEntry? = null, val slot: Int? = null) : Held
    data class Part(val zone: HomeZone, override val at: Rect?) : Held
    data class Widget(val group: Int, val id: Int, override val at: Rect?) : Held
    data class Action(val suggestion: TileSuggestion, override val at: Rect?) : Held
    /** An action that needs one more thing: how long, how bright, which app. */
    data class Ask(val tile: Tile, override val at: Rect?) : Held
    /** One of the people he calls. */
    data class Person(val friend: Friend, override val at: Rect?) : Held
    /** The wallpaper. */
    data class Home(override val at: Rect?) : Held
    /** Home put away. */
    data class Away(override val at: Rect?) : Held
}

/** What the parts of home do when they are touched, and the icons they draw. */
@Stable
interface HomeTouch {
    suspend fun icon(app: AppEntry, px: Int): Bitmap?
    /** The app's sign in one colour, or null when its icon has no clean one. */
    suspend fun sign(app: AppEntry, px: Int): Bitmap?
    suspend fun icon(shortcut: ShortcutEntry, px: Int): Bitmap?
    fun open(entry: RowEntry, at: Rect?)
    fun open(app: AppEntry, slot: Int, at: Rect?)
    fun use(tile: Tile, at: Rect?)
    fun hold(held: Held)
    /** The hold turned into carrying: its card goes away, and [carried] follows the finger at ([x], [y]) in the window. */
    fun carry(carried: Carried, x: Float, y: Float)
    /** The finger let go; without [land] the system took the gesture away and nothing is dropped. */
    fun letGo(land: Boolean)
    fun chooseDockApp(slot: Int)
    fun search()
}

internal suspend fun HomeTouch.icon(e: RowEntry, px: Int): Bitmap? = e.shortcut?.let { icon(it, px) } ?: icon(e.app, px)
