package com.muthukumar.augur.feature.search

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.faded
import dev.tint.Avatar
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable
import kotlin.math.abs

/** Where search's pictures come from. */
@Stable
internal class SearchIcons(
    val app: suspend (AppEntry, Int) -> Bitmap?,
    val shortcut: suspend (ShortcutEntry, Int) -> Bitmap?,
    val photo: suspend (Contact) -> Bitmap?,
)

/** The picture of an app or a person in the grid, and of a row in the results. */
internal val CELL_ICON = 52.dp
internal val ROW_ICON = 40.dp
/** Apps and people side by side, before typing and in the results. */
internal const val COLUMNS = 4

/** Where something is in the window, asked for when it is tapped. */
@Stable
internal class Bounds {
    private var at: LayoutCoordinates? = null
    val track: Modifier = Modifier.onGloballyPositioned { at = it }
    fun now(): Rect? = at?.takeIf { it.isAttached }?.boundsInWindow()
}

/** [app]'s icon, with a dot while something waits in it; [dust] greys and fades the icon, not the dot. */
@Composable
internal fun AppFace(app: AppEntry, size: Dp, waiting: Map<String, List<Note>>, icons: SearchIcons, bounds: Bounds, dust: Float = 0f) {
    Box {
        AppIcon(app.key, size, bounds.track.faded(dust)) { icons.app(app, it) }
        if (waiting[app.pkg].orEmpty().any { it.ongoing == null }) Waits(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp))
    }
}

/** A picture with its name under it: an app or a person, the same wherever they stand side by side. */
@Composable
internal fun Cell(name: String, onClick: () -> Unit, modifier: Modifier = Modifier, words: String = name, color: Color = Tint.colors.ink, onLongClick: (() -> Unit)? = null, picture: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().pressable(scale = .94f, onLongClick = onLongClick, onClick = onClick)
            .then(if (words != name) Modifier.semantics(mergeDescendants = true) { contentDescription = words } else Modifier)
            .padding(horizontal = 3.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        picture()
        Text(name, style = Tint.type.caption, color = color, maxLines = 1, align = TextAlign.Center)
    }
}

/** Something waits here; how many doesn't matter. */
@Composable
private fun Waits(modifier: Modifier) = Box(modifier.size(11.dp).clip(CircleShape).background(Tint.colors.surface).padding(1.5.dp).clip(CircleShape).background(Tint.colors.ink))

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
