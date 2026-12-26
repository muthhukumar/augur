package com.muthukumar.augur.feature.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Installing
import com.muthukumar.augur.core.context.OngoingKind
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.AppSign
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Ground
import com.muthukumar.augur.core.design.Grounds
import com.muthukumar.augur.core.design.OnGround
import com.muthukumar.augur.core.design.rememberAppHue
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.engine.Usual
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

/** What the things above the suggested apps do. */
internal interface NowTouch : DayTouch {
    suspend fun icon(app: AppEntry, px: Int): Bitmap?
    suspend fun sign(app: AppEntry, px: Int): Bitmap?
    fun open(now: Now)
    fun dismiss(now: Now)
    fun name(place: Now.NamePlace, name: String)
    /** Pauses the music or goes on, or has the music you usually play start. */
    fun play(now: Now)
    fun skip(ahead: Boolean)
    fun seek(ms: Long)
    /** He [knew] the word, or wants it again soon. */
    fun answer(word: Now.Word, knew: Boolean)
}

/** About how high things are until they have been measured. */
private val MUSIC_HEIGHT = 114.dp
internal val OPEN_HEIGHT = 136.dp
private val ROW_HEIGHT = 61.dp
private val CHOICE_HEIGHT = 48.dp
/** This much more than usual, and a card has opened further. */
private val GROWN = 32.dp
/** He asked for at most three. */
private const val MOST = 3

/** What was last shown, for as long as it takes to leave. */
private class Leaving(var now: Now? = null)

/**
 * What is going on now, above the suggested apps: the music in a card of its own when [room] allows it, and at
 * most three other things as a stack.
 */
@Composable
internal fun NowStack(things: List<Now>, room: Dp, touch: NowTouch) {
    val music = things.firstOrNull { it is Now.Playing || it is Now.Listen }
    val rest = things.filter { it !== music }
    // How high the card really is for this song: a long name can take the room it had.
    val density = LocalDensity.current
    var height by remember(music?.let(::words)) { mutableStateOf(MUSIC_HEIGHT) }
    // Which one he opened. Whether the music has a card must not follow from what is measured below it: that would
    // change what is open, and so what is measured, without end.
    var front by remember { mutableStateOf<Any?>(null) }
    val card = music != null && room >= height + STACK_GAP + (openOf(rest, front)?.let(::heightOf) ?: 0.dp)
    val shown = remember { Leaving() }
    if (music != null) shown.now = music
    val motion = Tint.motion
    val here = LocalArrival.current.isNow
    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            card,
            enter = if (here) EnterTransition.None else fadeIn(motion.page()) + expandVertically(motion.page(), Alignment.Bottom),
            exit = if (here) ExitTransition.None else fadeOut(motion.page()) + shrinkVertically(motion.page(), Alignment.Bottom),
        ) {
            shown.now?.let { MusicCard(it, touch, Modifier.padding(bottom = if (rest.isEmpty()) 0.dp else 8.dp).onSizeChanged { height = with(density) { it.height.toDp() } }) }
        }
        Things(if (card) rest else things, room - STACK_GAP - if (card) height + 8.dp else 0.dp, touch, front) { front = it }
    }
}

/** The one he opened, or the most pressing one. */
private fun openOf(things: List<Now>, front: Any?): Now? = things.firstOrNull { it.id == front } ?: things.firstOrNull()

/** About how high [now] is when it is open. */
private fun heightOf(now: Now): Dp = if (now is Now.Choose) OPEN_HEIGHT + CHOICE_HEIGHT * now.tasks.size else OPEN_HEIGHT

/** The things as a stack: the first is open and says it all, with its button; the others are rows. Swipe one away when you've seen it. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Things(things: List<Now>, room: Dp, touch: NowTouch, front: Any?, onFront: (Any) -> Unit) {
    if (things.isEmpty()) return
    val open = openOf(things, front)!!
    // Cards are about as high as [heightOf] says; a task asking when it should come back opens further, and leaves room for fewer rows.
    val density = LocalDensity.current
    var height by remember(open.id) { mutableStateOf(heightOf(open)) }
    val rows = ((room - height) / ROW_HEIGHT).toInt().coerceIn(0, MOST - 1)
    val shown = listOf(open) + things.filter { it.id != open.id }.take(rows)
    val motion = Tint.motion
    val arrival = LocalArrival.current
    OnGround {
        LookaheadScope {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                shown.forEachIndexed { i, now ->
                    key(now.id) {
                        val there = remember { Animatable(0f) }
                        LaunchedEffect(Unit) { there.animateTo(1f, arrival.spec(motion.page())) }
                        val top = if (i == 0) 24.dp else 7.dp
                        val bottom = if (i == shown.lastIndex) 24.dp else 7.dp
                        val shape = RoundedCornerShape(top, top, bottom, bottom)
                        SwipeAway(
                            Modifier.fillMaxWidth().animateBounds(this@LookaheadScope, boundsTransform = { _, _ -> arrival.spec(motion.page()) }).graphicsLayer { alpha = there.value },
                            onAway = { touch.dismiss(now) },
                        ) { if (i == 0) Box(Modifier.onSizeChanged { s -> if (now is Now.Do || now is Now.Word) height = with(density) { s.height.toDp() }.takeIf { it > OPEN_HEIGHT + GROWN } ?: OPEN_HEIGHT }) { OpenThing(now, shape, room, touch) } else ThingRow(now, shape, touch) { onFront(now.id) } }
                    }
                }
            }
        }
    }
}

/** The colour of what a thing is about. */
@Composable
private fun groundOf(now: Now, touch: NowTouch): Ground {
    val app = appOf(now)
    val hue = app?.let { rememberAppHue(it.key) { px -> touch.icon(it, px) } }
    return when {
        now is Now.Said || now is Now.Needs -> Grounds.wrong
        app != null && hue != null -> Grounds.deep(hue)
        app != null -> Grounds.quiet()
        else -> Grounds.deep(
            when (now) {
                is Now.Night, is Now.Close, is Now.Quiet -> 275f
                is Now.Do, is Now.Choose -> 255f
                is Now.Battery -> if (now.power.charging) 145f else 40f
                is Now.NamePlace -> 150f
                is Now.Gap -> MessageKind.Info.hue
                else -> 85f
            },
        )
    }
}

private fun appOf(now: Now): AppEntry? = when (now) {
    is Now.Before -> now.back.app
    is Now.Habit -> now.app
    is Now.New -> now.app
    is Now.Ongoing -> now.app
    is Now.Playing -> now.app
    is Now.Listen -> now.app
    is Now.Do -> now.app
    is Now.Choose -> now.app
    is Now.Read -> now.app
    is Now.Word -> now.app
    is Now.Play -> now.app
    is Now.Fresh -> now.app
    else -> null
}

/** Who says it: the app, or the part of the phone. */
private fun source(now: Now): String = (if (now is Now.Choose) "Good morning" else appOf(now)?.label) ?: when (now) {
    is Now.Do -> "Northstar"
    is Now.Read -> "Atlas"
    is Now.Word -> "Fluency"
    is Now.Play -> "Braine"
    is Now.Close -> "Your day"
    is Now.Quiet -> "Good night"
    is Now.Night -> "Clock"
    is Now.Battery -> "Battery"
    is Now.Arriving -> "Arriving"
    is Now.NamePlace -> "Places"
    is Now.Ongoing -> now.note.ongoing!!.label
    else -> "Augur"
}

@Composable
private fun OpenThing(now: Now, shape: Shape, room: Dp, touch: NowTouch) {
    val ground = groundOf(now, touch)
    val color by animateColorAsState(ground.color, Tint.motion.page(), label = "ground")
    val (title, detail) = words(now)
    if (now is Now.Close && now.closing != null) return Stage(now.closing, shape, room, touch)
    // When a task should come back is asked in its card.
    var asking by remember(now.id) { mutableStateOf(false) }
    var turned by remember(now.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().pressable(
            enabled = now !is Now.Arriving && now !is Now.NamePlace && now !is Now.Choose && now !is Now.Quiet, scale = .98f,
            onLongClick = if (now is Now.Do && now.mark == null) { { asking = true } } else null,
        ) { touch.open(now) }
            .testTag("now:${now.id}").clip(shape).background(color).padding(start = 18.dp, end = 14.dp, top = 15.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Mark(now, 18.dp, ground.ink, touch)
            Text(source(now), style = Tint.type.label, color = ground.ink2, maxLines = 1)
        }
        Text(
            title, style = if (now is Now.Do && now.mark is Mark.Done) Tint.type.sectionTitle.copy(textDecoration = TextDecoration.LineThrough) else Tint.type.sectionTitle,
            color = ground.ink, maxLines = 2, modifier = Modifier.padding(top = 8.dp, end = 4.dp),
        )
        Picture(now, ground, touch)
        if (now is Now.Word) Meaning(turned || now.told != null, now.word, ground)
        if (now is Now.Do) GiveBack(asking && now.mark == null, now, ground, touch)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detail.orEmpty(), style = Tint.type.caption, color = ground.ink2, maxLines = 2, modifier = Modifier.weight(1f))
            when (now) {
                is Now.Do -> DoActions(now, ground, touch, asking) { asking = !asking }
                is Now.Word -> WordActions(now, ground, touch, turned) { turned = true }
                else -> Actions(now, ground, touch)
            }
        }
    }
}

/** What there is to do about it. */
@Composable
private fun RowScope.Actions(now: Now, ground: Ground, touch: NowTouch) {
    when (now) {
        is Now.Before -> Go("Back", ground) { touch.open(now) }
        is Now.Habit -> Go(if (now.scan != null) "Scan" else "Open", ground) { touch.open(now) }
        is Now.New -> Go("Open", ground) { touch.open(now) }
        is Now.Needs -> Go("Fix", ground) { touch.open(now) }
        is Now.Night -> Go("Alarms", ground) { touch.open(now) }
        is Now.NamePlace -> { Go("Home", ground) { touch.name(now, "Home") }; Go("Office", ground) { touch.name(now, "Office") } }
        is Now.Playing, is Now.Listen -> PlayButton(now, touch, 40.dp)
        is Now.Read -> Go("Read", ground) { touch.open(now) }
        is Now.Play -> Go("Play", ground) { touch.open(now) }
        is Now.Fresh -> if (now.app != null) Go("Open", ground) { touch.open(now) } else IconButton(Icons.Close, "Dismiss", { touch.dismiss(now) }, size = 40.dp, tint = ground.ink)
        is Now.Close -> Go("Close", ground) { touch.close(CloseTap.BEGIN) }
        is Now.Quiet -> Go("Colour back", ground) { touch.wake() }
        is Now.Said, is Now.Gap, Now.Settling -> IconButton(Icons.Close, "Dismiss", { touch.dismiss(now) }, size = 40.dp, tint = ground.ink)
        is Now.Arriving, is Now.Ongoing, is Now.Battery, is Now.Do, is Now.Word, is Now.Choose -> Unit
    }
}

/** The thing drawn as what it is: the night that is left, the charge, how far a download or a song has come. */
@Composable
private fun Picture(now: Now, ground: Ground, touch: NowTouch) {
    when (now) {
        is Now.Night -> Column(Modifier.fillMaxWidth().padding(top = 12.dp).clearAndSetSemantics { }) {
            Part(1f - now.part, 1f, ground, 12.dp)
            Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                for (t in listOf(now.from, now.alarm)) Text(t, style = Tint.type.label, color = ground.ink2)
            }
        }
        is Now.Battery -> Part(0f, now.power.percent / 100f, ground, 12.dp, Modifier.padding(top = 12.dp))
        is Now.Arriving -> Part(0f, now.app.progress, ground, 6.dp, Modifier.padding(top = 12.dp))
        is Now.Ongoing -> now.note.progress?.let { Part(0f, it, ground, 6.dp, Modifier.padding(top = 12.dp)) }
        is Now.Playing -> SongLine(now, touch, Modifier.padding(top = 12.dp))
        is Now.Choose -> Choices(now, ground, touch)
        is Now.Read -> if (now.reading.progress > 0f) Part(0f, now.reading.progress, ground, 6.dp, Modifier.padding(top = 12.dp))
        else -> Unit
    }
}

/** A bar whose stretch [from]..[to] is there and the rest is gone. */
@Composable
private fun Part(from: Float, to: Float, ground: Ground, height: Dp, modifier: Modifier = Modifier) = Box(
    modifier.fillMaxWidth().height(height).drawBehind {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(ground.ink.copy(alpha = .16f), cornerRadius = round)
        val left = size.width * from.coerceIn(0f, 1f)
        val width = (size.width * to.coerceIn(0f, 1f) - left).coerceAtLeast(size.height)
        drawRoundRect(ground.ink, Offset(left.coerceAtMost(size.width - width), 0f), Size(width, size.height), round)
    },
)

/** A thing that waits its turn: a tap does it, as its button would. */
@Composable
private fun ThingRow(now: Now, shape: Shape, touch: NowTouch, onOpen: () -> Unit) {
    val c = Tint.colors
    val (title, detail) = words(now)
    Row(
        Modifier.fillMaxWidth().pressable(enabled = now !is Now.Arriving, scale = .98f) { if (now is Now.NamePlace || now is Now.Do || now is Now.Word || now is Now.Choose || now is Now.Close || now is Now.Quiet) onOpen() else touch.open(now) }
            .testTag("now:${now.id}").clip(shape).background(c.surface).heightIn(min = 58.dp).padding(start = 12.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RoundMark(now, touch)
        Column(Modifier.weight(1f)) {
            Text(title, style = Tint.type.rowStrong, color = c.ink, maxLines = 1)
            if (detail != null) Text(detail, style = Tint.type.caption, color = c.ink2, maxLines = 1)
        }
        when (now) {
            is Now.Playing, is Now.Listen -> PlayButton(now, touch, 40.dp)
            is Now.Before -> Text("Back", style = Tint.type.label, color = c.ink2)
            is Now.Arriving -> Text("${(now.app.progress * 100).toInt()}%", style = Tint.type.label, color = c.ink2)
            is Now.Night -> Text(now.alarm, style = Tint.type.label, color = c.ink2)
            else -> Unit
        }
    }
}

/** The thing's sign on a round ground of its colour; an app arriving fills up, and music shows its cover. */
@Composable
private fun RoundMark(now: Now, touch: NowTouch) {
    val size = 38.dp
    when (now) {
        is Now.Arriving -> ArrivingIcon(now.app, size)
        is Now.Playing, is Now.Listen -> Cover(now, size, touch)
        else -> {
            val ground = groundOf(now, touch)
            Box(Modifier.size(size).clip(CircleShape).background(ground.color), contentAlignment = Alignment.Center) { Mark(now, 20.dp, ground.ink, touch) }
        }
    }
}

/** What a thing is about, small and in one colour: the app's sign, or what kind of news it is. */
@Composable
private fun Mark(now: Now, size: Dp, ink: Color, touch: NowTouch) {
    val app = appOf(now)
    if (app != null) AppSign(app.key, size, ink, load = { touch.sign(app, it) }) { AppIcon(app.key, size) { touch.icon(app, it) } }
    else Icon(
        when (now) {
            is Now.Night, is Now.Close, is Now.Quiet -> AugurIcons.Moon
            is Now.Do, is Now.Choose -> Icons.Check
            is Now.Read, is Now.Word -> Icons.Book
            is Now.Battery -> AugurIcons.Battery
            is Now.Arriving, is Now.Fresh -> Icons.Package
            is Now.NamePlace -> AugurIcons.Place
            is Now.Gap -> Icons.Pulse
            is Now.Ongoing -> now.note.ongoing!!.icon
            is Now.Said, is Now.Needs -> Icons.Warn
            else -> Icons.Spark
        },
        tint = ink, size = size,
    )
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

/** An app arriving: its icon, filled with [Water] as far as its installer has got. */
@Composable
private fun ArrivingIcon(app: Installing, size: Dp) {
    val fill = @Composable { alpha: Float, modifier: Modifier ->
        val icon = app.icon
        if (icon != null) Image(icon.asImageBitmap(), null, modifier.size(size).graphicsLayer { this.alpha = alpha })
        else Box(modifier.size(size).clip(CircleShape).background(Tint.colors.ink.copy(alpha = .8f * alpha)), contentAlignment = Alignment.Center) {
            Icon(Icons.Package, tint = Tint.colors.surface, size = size * .5f)
        }
    }
    val water = LocalWater.current
    val body = remember { Path() }
    val line = remember { Path() }
    Box(Modifier.size(size)) {
        fill(.25f, Modifier)
        fill(1f, Modifier.fillMaxSize().drawWithContent {
            water.shape(body, line, center, this.size.minDimension / 2, app.progress, own = 1f)
            clipPath(body) { this@drawWithContent.drawContent() }
            drawPath(line, Color.White.copy(alpha = .5f), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
        })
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
    is Now.Before -> "Back to ${now.back.app.label}" to "You left it for ${now.back.after.label}"
    is Now.Habit -> (if (now.scan != null) "Scan with ${now.app.label}" else "Open ${now.app.label}") to "You open it about now on most days"
    is Now.Do -> now.task.title to when (val m = now.mark) {
        null -> if (now.star) "Matters most today" else now.says
        Mark.Saving -> "Saving it in Northstar"
        is Mark.Done -> "Done at ${m.at}, saved in Northstar"
        is Mark.Back -> "Comes back ${m.says}"
        Mark.Failed -> "Northstar didn’t save it"
    }
    is Now.Choose -> "Which one matters most?" to "It leads your list all day"
    is Now.Read -> now.reading.title to listOfNotNull(
        if (now.reading.today) "Saved today" else null, now.reading.site.ifEmpty { null }, now.reading.minutes.takeIf { it > 0 }?.let { "$it min" + if (now.reading.progress > 0f) " left" else "" },
    ).joinToString(" · ").ifEmpty { null }
    is Now.Word -> now.word.word to when (now.told) {
        null -> listOf(now.word.pos, now.word.said).filter { it.isNotEmpty() }.joinToString(" · ")
        Told.SAVING -> "Saving it in Fluency"
        Told.KNEW -> "You knew it. Fluency asks again later"
        Told.AGAIN -> "Fluency brings it back soon"
        Told.FAILED -> "Fluency didn’t save it"
    }
    is Now.Play -> "Play ${now.game.title}" to now.game.line
    is Now.Fresh -> "${now.update.label} was updated" to now.update.news.ifEmpty { "Version ${now.update.version}" }
    is Now.Close -> "Close the day" to listOfNotNull(
        "${now.done} done".takeIf { now.done > 0 }, "${now.left} left".takeIf { now.left > 0 }, now.alarm?.let { "alarm at $it" } ?: "no alarm yet",
    ).joinToString(", ").replaceFirstChar(Char::uppercase)
    is Now.Quiet -> "Quiet until ${now.until}" to "${now.left} from now. People in your contacts still ring."
    is Now.Night -> "${span(now.minutes)} until your alarm" to "If you sleep now"
    is Now.Battery -> (if (now.power.charging) "Full at about ${now.until}" else "Lasts until about ${now.until}") to "${now.power.percent}% now"
    is Now.New -> "${now.app.label} is new" to "You haven't opened it yet"
    is Now.Gap -> "Some activity wasn't recorded" to "${now.range}. Suggestions may be less sure today."
    is Now.NamePlace -> "What is this place?" to "You've been here ${now.visits} times"
    Now.Settling -> "Suggestions settle in this week" to "Hold any part of home to change it"
}

/** "7 h 35", "45 min". */
internal fun span(minutes: Int): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h" + if (minutes % 60 == 0) "" else " %02d".format(minutes % 60)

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
