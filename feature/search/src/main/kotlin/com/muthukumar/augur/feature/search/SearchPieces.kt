package com.muthukumar.augur.feature.search

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.faded
import dev.tint.Avatar
import dev.tint.CountBadge
import dev.tint.Tint
import kotlin.math.abs

/** Where search's pictures come from. */
@Stable
internal class SearchIcons(
    val app: suspend (AppEntry, Int) -> Bitmap?,
    val sign: suspend (AppEntry, Int) -> Bitmap?,
    val shortcut: suspend (ShortcutEntry, Int) -> Bitmap?,
    val photo: suspend (Contact) -> Bitmap?,
)

/** Every list draws icons at this size, so one loaded for the A–Z list is there at once for a result. */
internal val ICON = 40.dp

/** Where something is in the window, asked for when it is tapped. */
@Stable
internal class Bounds {
    private var at: LayoutCoordinates? = null
    val track: Modifier = Modifier.onGloballyPositioned { at = it }
    fun now(): Rect? = at?.takeIf { it.isAttached }?.boundsInWindow()
}

/** [app]'s icon with how many notifications it has waiting; [dust] greys and fades the icon, not the badge. */
@Composable
internal fun AppFace(app: AppEntry, waiting: Map<String, List<Note>>, icons: SearchIcons, bounds: Bounds, dust: Float = 0f) {
    Box {
        AppIcon(app.key, ICON, bounds.track.faded(dust)) { icons.app(app, it) }
        CountBadge(waiting[app.pkg].orEmpty().count { it.ongoing == null }, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-5).dp))
    }
}

@Composable
internal fun ContactFace(contact: Contact, icons: SearchIcons) {
    if (contact.photo != null) AppIcon("contact:${contact.id}", ICON, Modifier.clip(CircleShape)) { icons.photo(contact) }
    else Avatar(initials(contact.name), hueOf(contact.name), size = ICON)
}

internal fun initials(name: String): String =
    name.split(' ').mapNotNull { word -> word.firstOrNull { it.isLetter() }?.uppercase() }.let { listOfNotNull(it.firstOrNull(), it.drop(1).lastOrNull()) }.joinToString("")

/** Someone without a photo keeps one colour, made from their name. */
internal fun hueOf(name: String): Float = abs(name.hashCode() % 360).toFloat()

/** Rows of one list sit 3 dp apart and only the outer corners are fully round, like Tint's stacks. */
@Composable
internal fun stackShape(first: Boolean, last: Boolean): Shape {
    val outer = Tint.shapes.cardRadius - 4.dp
    val inner = 7.dp
    val top = if (first) outer else inner
    val bottom = if (last) outer else inner
    return RoundedCornerShape(top, top, bottom, bottom)
}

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
