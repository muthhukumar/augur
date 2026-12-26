package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.muthukumar.augur.core.context.Playback
import com.muthukumar.augur.core.context.Position
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.rememberAppHue
import dev.tint.HueBar
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.LoadingBar
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable
import kotlinx.coroutines.delay

/** About how high the music card is, until it has been measured, and the line under it. */
private val CARD_HEIGHT = 114.dp
private val LINE_HEIGHT = 62.dp

/** What was last shown, for as long as it takes to leave. */
private class Leaving(var now: Now? = null)

/**
 * What is going on now, above the suggested apps: the music in a card of its own when [room] allows it,
 * and everything else in the line under it.
 */
@Composable
internal fun NowStack(things: List<Now>, room: Dp, touch: NowTouch) {
    val music = things.firstOrNull { it is Now.Playing || it is Now.Listen }
    val rest = things.filter { it !== music }
    // How high the card really is for this song: a long name or large letters can take the room it had.
    val density = LocalDensity.current
    var height by remember(music?.let(::words)) { mutableStateOf(CARD_HEIGHT) }
    val card = music != null && room >= height + STACK_GAP + if (rest.isEmpty()) 0.dp else LINE_HEIGHT
    val shown = remember { Leaving() }
    if (music != null) shown.now = music
    val motion = Tint.motion
    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            card, enter = fadeIn(motion.page()) + expandVertically(motion.page(), Alignment.Bottom), exit = fadeOut(motion.page()) + shrinkVertically(motion.page(), Alignment.Bottom),
        ) {
            shown.now?.let { MusicCard(it, touch, Modifier.padding(bottom = if (rest.isEmpty()) 0.dp else 8.dp).onSizeChanged { height = with(density) { it.height.toDp() } }) }
        }
        NowLine(if (card) rest else things, touch)
    }
}

/**
 * The music: its cover, how far the song is, and the way to pause it or change it, in the cover's own
 * colour. A tap opens its player, a drag along the bar moves through the song, a swipe sends the card away.
 */
@Composable
internal fun MusicCard(now: Now, touch: NowTouch, modifier: Modifier = Modifier) {
    val c = Tint.colors
    val song = (now as? Now.Playing)?.music?.playback
    val palette = musicHue(now, touch)?.let { c.hue(it) }
    val ink = palette?.ink ?: c.ink
    val ink2 = palette?.ink2 ?: c.ink2
    val (title, detail) = words(now)
    // On a small screen the song's name needs the room of the way back.
    val wide = LocalWindowInfo.current.containerDpSize.width >= 340.dp
    SwipeAway(modifier.fillMaxWidth(), onAway = { touch.dismiss(now) }) {
        Column(
            Modifier.fillMaxWidth().pressable(scale = .98f) { touch.open(now) }.testTag("music")
                .onWallpaper(RoundedCornerShape(26.dp), palette?.surface ?: c.surface).padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Cover(now, 60.dp, touch)
                Column(Modifier.weight(1f)) {
                    Text(title, style = Tint.type.rowStrong, color = ink, maxLines = 2)
                    if (detail != null) Text(detail, style = Tint.type.caption, color = ink2, maxLines = 2)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (song?.hasPrevious == true && wide) IconButton(AugurIcons.Previous, "Previous song", { touch.skip(false) }, size = 40.dp, tint = ink)
                    PlayButton(now, touch, 48.dp)
                    if (song?.hasNext == true) IconButton(AugurIcons.Next, "Next song", { touch.skip(true) }, size = 40.dp, tint = ink)
                }
            }
            val length = song?.lengthMs
            val position = song?.position
            if (length != null && position != null) SongBar(song, length, position, palette?.accent ?: c.ink, ink2, touch::seek)
        }
    }
}

/** The cover with its player's icon in the corner; without a cover, the player's icon. */
@Composable
internal fun Cover(now: Now, size: Dp, touch: NowTouch) {
    val app = (now as? Now.Playing)?.app ?: (now as? Now.Listen)?.app
    val cover = (now as? Now.Playing)?.music?.playback?.cover
    Box(Modifier.size(size)) {
        when {
            cover != null -> Image(cover.asImageBitmap(), null, Modifier.size(size).clip(RoundedCornerShape(size * .27f)), contentScale = ContentScale.Crop)
            app != null -> AppIcon(app.key, size) { touch.icon(app, it) }
            else -> Sign(AugurIcons.Music, 320f, size)
        }
        if (cover != null && app != null) AppIcon(app.key, size * .36f, Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp)) { touch.icon(app, it) }
    }
}

@Composable
internal fun PlayButton(now: Now, touch: NowTouch, size: Dp) {
    val c = Tint.colors
    val palette = musicHue(now, touch)?.let { c.hue(it) }
    val asked = (now as? Now.Listen)?.asked == true
    val playing = (now as? Now.Playing)?.music?.playing == true
    Box(
        Modifier.size(size).pressable(enabled = !asked) { touch.play(now) }
            .semantics { contentDescription = if (asked) "Starting" else if (playing) "Pause" else "Play" }.testTag("play")
            .clip(CircleShape).background(palette?.accent ?: c.accent),
        contentAlignment = Alignment.Center,
    ) {
        val ink = palette?.onAccent ?: c.onAccent
        if (asked) LoadingBar(Modifier.size(size * .42f, 4.dp), color = ink) else Icon(if (playing) Icons.Pause else Icons.Play, tint = ink, size = size * .48f)
    }
}

/** The cover's hue, or its player's. */
@Composable
private fun musicHue(now: Now, touch: NowTouch): Float? {
    val app = (now as? Now.Playing)?.app ?: (now as? Now.Listen)?.app
    val song = (now as? Now.Playing)?.music?.playback
    val cover = song?.cover ?: return app?.let { rememberAppHue(it.key) { px -> touch.icon(it, px) } }
    return rememberAppHue("cover:${song.title}/${song.artist}") { cover }
}

/** Where the song is now, moving on while it plays and home is up. */
@Composable
private fun rememberMillis(position: Position): Long {
    var at by remember { mutableLongStateOf(position.now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(position, lifecycle) {
        at = position.now()
        if (position.speed != 0f) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { at = position.now(); delay(1000) } }
    }
    return at
}

/** How far the song is, for where there is no room for more. */
@Composable
internal fun SongLine(now: Now.Playing, touch: NowTouch, modifier: Modifier) {
    val song = now.music.playback
    val length = song.lengthMs ?: return
    val position = song.position ?: return
    HueBar(rememberMillis(position).toFloat() / length, musicHue(now, touch) ?: Tint.colors.userHue, modifier, height = 3.dp)
}

/** The song from its start to its end: touch or drag along it to go somewhere else in it. */
@Composable
private fun SongBar(song: Playback, length: Long, position: Position, color: Color, ink: Color, onSeek: (Long) -> Unit) {
    val at = rememberMillis(position)
    var drag by remember { mutableStateOf<Float?>(null) }
    val part = drag ?: (at.toFloat() / length).coerceIn(0f, 1f)
    val seek by rememberUpdatedState(onSeek)
    val end by rememberUpdatedState(length)
    val style = Tint.type.label.copy(fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(clock((part * length).toLong()), style = style, color = ink, maxLines = 1)
        Box(
            Modifier.weight(1f).height(28.dp).testTag("song")
                .semantics(mergeDescendants = true) { // a control of its own inside the card
                    contentDescription = "Song"
                    progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
                    if (song.seeks) setProgress { onSeek((it.coerceIn(0f, 1f) * length).toLong()); true }
                }
                .then(
                    if (!song.seeks) Modifier else Modifier
                        .pointerInput(Unit) { detectTapGestures { seek((it.x / size.width * end).toLong().coerceIn(0, end)) } }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                                onDragEnd = { drag?.let { seek((it * end).toLong()) }; drag = null },
                                onDragCancel = { drag = null },
                            ) { change, _ -> change.consume(); drag = (change.position.x / size.width).coerceIn(0f, 1f) }
                        },
                )
                .drawBehind {
                    val thick = (if (drag != null) 8.dp else 5.dp).toPx()
                    val top = (size.height - thick) / 2
                    val round = CornerRadius(thick / 2)
                    drawRoundRect(color.copy(alpha = .22f), Offset(0f, top), Size(size.width, thick), round)
                    drawRoundRect(color, Offset(0f, top), Size((size.width * part).coerceAtLeast(thick), thick), round)
                },
        )
        Text(clock(length), style = style, color = ink, maxLines = 1)
    }
}

/** "3:53", or "1:02:07" for something longer than an hour. */
internal fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s < 3600) "%d:%02d".format(s / 60, s % 60) else "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}
