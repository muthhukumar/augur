package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Installing
import com.muthukumar.augur.core.context.OngoingKind
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.rememberAppHue
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.engine.Usual
import dev.tint.Button
import dev.tint.HueBar
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.MessageKind
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.pressable
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the now line's things do. */
internal interface NowTouch {
    suspend fun icon(app: AppEntry, px: Int): Bitmap?
    fun open(now: Now)
    fun dismiss(now: Now)
    fun name(place: Now.NamePlace, name: String)
    /** Pauses the music or goes on, or has the music you usually play start. */
    fun play(now: Now)
    fun skip(ahead: Boolean)
    fun seek(ms: Long)
}

/**
 * One line above the suggested apps for what is going on now: a task to go back to, an app arriving,
 * something Augur needs. The first thing speaks; the others wait beside it as small marks, and a tap
 * brings one forward. Swipe the line away when you've seen it.
 */
@Composable
internal fun NowLine(things: List<Now>, touch: NowTouch, modifier: Modifier = Modifier) {
    var front by remember { mutableStateOf<Any?>(null) }
    val speaking = things.firstOrNull { it.id == front } ?: things.firstOrNull()
    val motion = Tint.motion
    AnimatedContent(
        speaking, modifier.fillMaxWidth(),
        transitionSpec = { fadeIn(motion.page()) togetherWith fadeOut(motion.page()) }, contentKey = { it?.id }, label = "now",
    ) { now ->
        if (now != null) Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            key(now.id) { SwipeAway(Modifier.weight(1f), onAway = { touch.dismiss(now) }) { Speaking(now, touch) } }
            things.filter { it.id != now.id }.take(MARKS).forEach { other ->
                Box(
                    Modifier.size(52.dp).pressable { front = other.id }.semantics { contentDescription = words(other).first }.testTag("mark:${other.id}")
                        .onWallpaper(CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Mark(other, 32.dp, touch) }
            }
        }
    }
}

private const val MARKS = 2

@Composable
private fun Speaking(now: Now, touch: NowTouch) {
    val c = Tint.colors
    val (title, detail) = words(now)
    Row(
        Modifier.fillMaxWidth()
            .pressable(enabled = now !is Now.Arriving, scale = .98f) { touch.open(now) }
            .testTag("now:${now.id}")
            .onWallpaper(RoundedCornerShape(26.dp))
            .heightIn(min = 52.dp)
            .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Mark(now, 36.dp, touch)
        Column(Modifier.weight(1f)) {
            Text(title, style = Tint.type.rowStrong, color = c.ink, maxLines = 2)
            if (detail != null) Text(detail, style = Tint.type.caption, color = c.ink2, maxLines = 2)
            val progress = (now as? Now.Ongoing)?.note?.progress
            if (progress != null) HueBar(progress, rememberAppHue(now.note.pkg) { px -> now.app?.let { touch.icon(it, px) } } ?: c.userHue, Modifier.padding(top = 5.dp, end = 8.dp), height = 3.dp)
            if (now is Now.Playing) SongLine(now, touch, Modifier.padding(top = 5.dp, end = 8.dp))
        }
        when (now) {
            is Now.Playing, is Now.Listen -> PlayButton(now, touch, 40.dp)
            is Now.New -> Button("Open", { touch.open(now) }, small = true)
            is Now.Needs -> Button("Fix", { touch.open(now) }, small = true)
            is Now.NamePlace -> {
                Button("Home", { touch.name(now, "Home") }, small = true)
                Button("Office", { touch.name(now, "Office") }, small = true)
            }
            is Now.Said, is Now.Gap, Now.Settling -> IconButton(Icons.Close, "Dismiss", { touch.dismiss(now) }, size = 40.dp, tint = c.ink2)
            is Now.Arriving, is Now.Ongoing -> Unit
        }
    }
}

/** The thing itself, small: the app, or what kind of news it is. */
@Composable
private fun Mark(now: Now, size: Dp, touch: NowTouch) {
    when (now) {
        is Now.Arriving -> ArrivingIcon(now.app, size)
        is Now.New -> AppIcon(now.app.key, size) { touch.icon(now.app, it) }
        is Now.Ongoing -> {
            val app = now.app
            if (app != null) AppIcon(app.key, size) { touch.icon(app, it) } else Sign(now.note.ongoing!!.icon, 200f, size)
        }
        is Now.Playing, is Now.Listen -> Cover(now, size, touch)
        is Now.Said, is Now.Needs -> Sign(Icons.Warn, MessageKind.Warning.hue, size)
        is Now.Gap -> Sign(Icons.Pulse, MessageKind.Info.hue, size)
        is Now.NamePlace -> Sign(AugurIcons.Place, 150f, size)
        Now.Settling -> Sign(Icons.Spark, 85f, size)
    }
}

@Composable
internal fun Sign(icon: TintIcon, hue: Float, size: Dp) {
    val p = Tint.colors.hue(hue)
    Box(Modifier.size(size).clip(CircleShape).background(p.surface2), contentAlignment = Alignment.Center) { Icon(icon, tint = p.accent, size = size * .52f) }
}

private val OngoingKind.icon: TintIcon
    get() = when (this) {
        OngoingKind.NAVIGATION -> AugurIcons.Navigate
        OngoingKind.MEDIA -> AugurIcons.Music
        OngoingKind.CALL -> AugurIcons.Call
        OngoingKind.STOPWATCH -> AugurIcons.Timer
        OngoingKind.PROGRESS -> Icons.Download
    }

/** An app arriving: its icon, filled from the bottom as far as its installer has got. */
@Composable
private fun ArrivingIcon(app: Installing, size: Dp) {
    val fill = @Composable { alpha: Float, modifier: Modifier ->
        val icon = app.icon
        if (icon != null) Image(icon.asImageBitmap(), null, modifier.size(size).graphicsLayer { this.alpha = alpha })
        else Box(modifier.size(size).clip(CircleShape).background(Tint.colors.ink.copy(alpha = .8f * alpha)), contentAlignment = Alignment.Center) {
            Icon(Icons.Package, tint = Tint.colors.surface, size = size * .5f)
        }
    }
    Box(Modifier.size(size)) {
        fill(.25f, Modifier)
        fill(1f, Modifier.fillMaxSize().drawWithContent { clipRect(top = this.size.height * (1f - app.progress)) { this@drawWithContent.drawContent() } })
    }
}

/** What each thing says: a title and the fact behind it. */
internal fun words(now: Now): Pair<String, String?> = when (now) {
    is Now.Said -> now.text to null
    is Now.Needs -> now.missing.title to now.missing.without
    is Now.Arriving -> "Installing ${now.app.label ?: "an app"}" to
        listOfNotNull("${(now.app.progress * 100).toInt()}%", now.app.bytes?.let { "of ${megabytes(it)}" }).joinToString(" ")
    is Now.Ongoing -> {
        val app = now.app?.label
        (now.note.title ?: now.note.ongoing!!.label) to (listOfNotNull(now.note.text, app).joinToString(" · ").ifEmpty { null })
    }
    is Now.Playing -> {
        val song = now.music.playback
        val app = now.app?.label // its icon is on the cover, so it is named only for want of an artist
        (song.title ?: app ?: "Music") to (song.artist ?: app.takeIf { song.title != null })
    }
    is Now.Listen -> now.app.label to if (now.asked) "Starting the music" else habit(now.usual)
    is Now.New -> "${now.app.label} is new" to null
    is Now.Gap -> "Some activity wasn't recorded" to "${now.range}. Suggestions may be less sure today."
    is Now.NamePlace -> "What is this place?" to "You've been here ${now.visits} times"
    Now.Settling -> "Suggestions settle in this week" to "Hold any part of home to change it"
}

/** Why home offers music: "Played about now on 5 of your last 9 weekdays here". */
internal fun habit(u: Usual): String =
    "Played about now on ${u.days} of your last ${u.of} ${if (u.weekend) "weekend days" else "weekdays"}${if (u.named) " here" else ""}"

private fun megabytes(bytes: Long): String = if (bytes < 10_000_000) "%.1f MB".format(bytes / 1e6) else "${bytes / 1_000_000} MB"

/** Follows a sideways finger and goes past a third of its width, or with a flick. */
@Composable
internal fun SwipeAway(modifier: Modifier, onAway: () -> Unit, content: @Composable () -> Unit) {
    val haptics = rememberAugurHaptics()
    val motion = Tint.motion
    var width by remember { mutableFloatStateOf(1f) }
    var x by remember { mutableFloatStateOf(0f) }
    var past by remember { mutableStateOf(false) }
    Box(
        modifier
            .onSizeChanged { width = it.width.toFloat() }
            .draggable(
                rememberDraggableState { d ->
                    x += d
                    val now = abs(x) > width / 3
                    if (now != past) { past = now; haptics.threshold(now) }
                },
                Orientation.Horizontal,
                onDragStopped = { v ->
                    val away = past || abs(v) > 2000f
                    past = false
                    try {
                        animate(x, if (!away) 0f else if (x + v * .05f < 0) -width else width, v, motion.page()) { value, _ -> x = value }
                    } finally {
                        if (away) onAway() // a new touch can cut the animation short; the decision stands
                    }
                },
            )
            .semantics { customActions = listOf(CustomAccessibilityAction("Dismiss") { onAway(); true }) }
            .offset { IntOffset(x.roundToInt(), 0) }
            .graphicsLayer { alpha = 1f - (abs(x) / width).coerceIn(0f, 1f) },
    ) { content() }
}
