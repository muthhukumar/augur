package com.muthukumar.augur.feature.search

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.IconMemo
import dev.tint.Avatar
import dev.tint.Tint
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest

/** Where search's pictures come from. */
@Stable
internal class SearchIcons(
    val app: suspend (AppEntry, Int) -> Bitmap?,
    val shortcut: suspend (ShortcutEntry, Int) -> Bitmap?,
    val photo: suspend (Contact) -> Bitmap?,
)

/**
 * Loads the icons search opens with while home is at rest, so that they are there in its first frame. They are given to
 * the GPU here too, one by one: otherwise that first frame uploads all of them at once, and he waits for it.
 */
suspend fun warmSearch(host: SearchHost, density: Density) {
    val px = with(density) { PICTURE.roundToPx() }
    host.apps.collectLatest { apps -> for (app in apps) host.icon(app, px)?.let { IconMemo.put(app.key, px, it); it.prepareToDraw() } }
}

/** Where something is in the window, asked for when it is tapped. */
@Stable
internal class Bounds {
    private var at: LayoutCoordinates? = null
    val track: Modifier = Modifier.onGloballyPositioned { at = it }
    fun now(): Rect? = at?.takeIf { it.isAttached }?.boundsInWindow()
}

/** [app]'s icon, with a dot while something [waits] in it; [dust] greys and fades the icon, not the dot. */
@Composable
internal fun AppFace(app: AppEntry, size: Dp, waiting: Map<String, List<Note>>, icons: SearchIcons, dust: () -> Float, waits: Boolean = true) {
    Box {
        AppIcon(app.key, size, faded = dust) { icons.app(app, it) }
        if (waits && waiting[app.pkg].orEmpty().any { it.ongoing == null }) Waits(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp))
    }
}

/** Something waits here; how many doesn't matter. */
@Composable
private fun Waits(modifier: Modifier) = Box(modifier.size(15.dp).clip(CircleShape).background(Tint.colors.surface).padding(2.dp).clip(CircleShape).background(Tint.colors.ink))

@Composable
internal fun ContactFace(contact: Contact, icons: SearchIcons, size: Dp) {
    if (contact.photo != null) AppIcon("contact:${contact.id}", size, Modifier.clip(CircleShape)) { icons.photo(contact) }
    else Avatar(initials(contact.name), hueOf(contact.name), size = size)
}

internal fun initials(name: String): String =
    name.split(' ').mapNotNull { word -> word.firstOrNull { it.isLetter() }?.uppercase() }.let { listOfNotNull(it.firstOrNull(), it.drop(1).lastOrNull()) }.joinToString("")

/** Someone without a photo keeps one colour, made from their name. */
internal fun hueOf(name: String): Float = abs(name.hashCode() % 360).toFloat()

/**
 * Pulling down closes search when the list was already at its top as the finger went down: a scroll that
 * ends at the top doesn't.
 */
@Composable
internal fun rememberPullToClose(onClose: () -> Unit): NestedScrollConnection {
    val close by rememberUpdatedState(onClose)
    val far = with(LocalDensity.current) { 96.dp.toPx() }
    return remember(far) {
        object : NestedScrollConnection {
            private var pulled = 0f
            private var scrolled = false

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.y != 0f) scrolled = true
                if (!scrolled) pulled += available.y
                if (pulled > far) {
                    pulled = 0f
                    scrolled = true
                    close()
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                pulled = 0f
                scrolled = false
                return Velocity.Zero
            }
        }
    }
}
