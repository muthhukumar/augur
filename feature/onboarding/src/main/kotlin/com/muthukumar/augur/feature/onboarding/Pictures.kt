package com.muthukumar.augur.feature.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.design.AugurIcons
import dev.tint.CountBadge
import dev.tint.HueMark
import dev.tint.Icon
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.TintIcon
import dev.tint.appear

/* The picture of each step. The apps, hours and places in them are examples. */

private const val CHAT = 150f
private const val CALENDAR = 35f
private const val MUSIC = 320f
private const val MAPS = 250f
private const val NOTES = 85f

/** The line of text under a picture. */
@Composable
internal fun Caption(text: String) =
    Text(text, style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 14.dp))

/** 0 to 1, once: how much of a picture is drawn. It starts when [start] is true and stays drawn after a rotation. */
@Composable
internal fun rememberDrawn(start: Boolean = true): Float {
    var done by rememberSaveable { mutableStateOf(false) }
    val drawn = remember { Animatable(if (done) 1f else 0f) }
    val spec = Tint.motion.page<Float>()
    LaunchedEffect(start) {
        if (start && !done) {
            drawn.animateTo(1f, spec)
            done = true
        }
    }
    return drawn.value
}

/** Step 1: home, its tiles sized by how sure Augur is. */
@Composable
internal fun TilesPicture() {
    Column(Modifier.clearAndSetSemantics { }) {
        Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Clock, tint = Tint.colors.ink2, size = 16.dp)
            Text("Tuesday, 8:12, at home", style = Tint.type.caption, color = Tint.colors.ink2)
        }
        Row(Modifier.fillMaxWidth().height(148.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SureTile(CHAT, Icons.Chat, "62%", Modifier.weight(1f).fillMaxHeight().appear(0), big = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SureTile(CALENDAR, Icons.Calendar, "21%", Modifier.weight(1f).fillMaxWidth().appear(1))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SureTile(MUSIC, AugurIcons.Music, "9%", Modifier.weight(1f).fillMaxHeight().appear(2))
                    SureTile(NOTES, Icons.Note, "5%", Modifier.weight(1f).fillMaxHeight().appear(3))
                }
            }
        }
    }
    Caption("The surer Augur is that you want an app now, the bigger its tile.")
}

@Composable
private fun SureTile(hue: Float, icon: TintIcon, sure: String, modifier: Modifier, big: Boolean = false) {
    val p = Tint.colors.hue(hue)
    Column(modifier.clip(RoundedCornerShape(if (big) 24.dp else 18.dp)).background(p.surface2).padding(if (big) 16.dp else 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Icon(icon, tint = p.accent, size = if (big) 36.dp else 20.dp)
        Text(sure, style = if (big) Tint.type.bigNumber else Tint.type.label, color = p.ink, maxLines = 1)
    }
}

private class Lane(val hue: Float, val icon: TintIcon, vararg val open: Pair<Float, Float>)

private val Lanes = listOf(
    Lane(CHAT, Icons.Chat, 7f to 7.8f, 12.2f to 13.2f, 18.5f to 19.3f, 21f to 22.4f),
    Lane(CALENDAR, Icons.Calendar, 8f to 8.6f, 9.4f to 10f, 14f to 14.6f),
    Lane(MUSIC, AugurIcons.Music, 8.6f to 9.4f, 17.4f to 18.5f),
    Lane(MAPS, AugurIcons.Navigate, 8.4f to 8.9f, 17.2f to 17.8f),
)

/** Step 2: apps over the hours of a day. */
@Composable
internal fun UsagePicture() {
    val c = Tint.colors
    val drawn = rememberDrawn()
    Column(Modifier.clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Lanes.forEach { lane ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HueMark(lane.hue, lane.icon, size = 32.dp)
                val mark = c.hue(lane.hue).mark
                Canvas(Modifier.weight(1f).height(18.dp)) {
                    val hour = size.width / 24
                    val line = 2.dp.toPx()
                    drawLine(c.surface3, Offset(0f, center.y), Offset(size.width, center.y), line, StrokeCap.Round)
                    clipRect(right = size.width * drawn) {
                        lane.open.forEach { (from, to) ->
                            drawRoundRect(mark, Offset(from * hour, 0f), Size((to - from) * hour, size.height), CornerRadius(4.dp.toPx()))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 44.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("0", "6", "12", "18", "24").forEach { Text(it, style = Tint.type.label, color = c.ink2) }
        }
    }
    Caption("Which app, and when. Never what you do in it.")
}

/** A place on the map: where it is (0 to 1), and the times home was open there, as offsets from it in dp. */
private class Spot(val name: String, val hue: Float, val x: Float, val y: Float, val dots: List<Pair<Int, Int>>)

private val Spots = listOf(
    Spot("Home", 265f, .16f, .58f, listOf(0 to 0, 11 to -7, -10 to 6, 6 to 12, -8 to -11, 18 to 6, -19 to -3, 3 to -17)),
    Spot("Work", CALENDAR, .55f, .24f, listOf(0 to 0, 12 to 5, -11 to -6, 4 to -13, -6 to 11, 20 to -6)),
    Spot("Gym", CHAT, .86f, .62f, listOf(0 to 0, 10 to -8, -9 to 7, 7 to 10)),
)

/** Step 3: a small map. */
@Composable
internal fun PlacesPicture() {
    val c = Tint.colors
    val drawn = rememberDrawn()
    Box(Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(20.dp)).background(c.surface2).clearAndSetSemantics { }) {
        Canvas(Modifier.fillMaxSize()) {
            fun at(x: Float, y: Float) = Offset(size.width * x, size.height * y)
            val street = 9.dp.toPx()
            listOf(
                at(-.1f, .46f) to at(1.1f, .5f), at(-.1f, .95f) to at(1.1f, .9f),
                at(.34f, -.1f) to at(.3f, 1.1f), at(.74f, -.1f) to at(.7f, 1.1f),
            ).forEach { (a, b) -> drawLine(c.surface, a, b, street) }
            val dashes = PathEffect.dashPathEffect(floatArrayOf(1f, 7.dp.toPx()))
            Spots.zipWithNext { a, b -> drawLine(c.ink2, at(a.x, a.y), at(b.x, b.y), 3.dp.toPx(), StrokeCap.Round, dashes) }
            Spots.forEach { spot ->
                val p = c.hue(spot.hue)
                drawCircle(p.surface, 34.dp.toPx(), at(spot.x, spot.y))
                spot.dots.forEach { (dx, dy) ->
                    // The dots gather into the place.
                    val spread = 2f - drawn
                    drawCircle(p.mark, 3.5.dp.toPx(), at(spot.x, spot.y) + Offset(dx.dp.toPx() * spread, dy.dp.toPx() * spread), alpha = drawn)
                }
            }
        }
        OnMap(.355f, .41f) { WayMark(AugurIcons.Walk) }
        OnMap(.705f, .43f) { WayMark(AugurIcons.Navigate) }
        Spots.forEach { OnMap(it.x, it.y, 44.dp) { Text(it.name, style = Tint.type.label, color = c.ink) } }
    }
    Caption("A dot for each time home was open. Dots that sit together become a place.")
}

/** [content] centred on a point of the map, or [below] it. */
@Composable
private fun BoxScope.OnMap(x: Float, y: Float, below: Dp = 0.dp, content: @Composable () -> Unit) {
    // A zero-size anchor keeps the point the same whatever the content's size.
    Box(Modifier.align(BiasAlignment(x * 2 - 1, y * 2 - 1)).size(1.dp).graphicsLayer { translationY = below.toPx() }) {
        Box(Modifier.align(Alignment.Center).wrapContentSize(unbounded = true), contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun WayMark(icon: TintIcon) {
    Box(Modifier.size(30.dp).clip(CircleShape).background(Tint.colors.elevated), contentAlignment = Alignment.Center) {
        Icon(icon, tint = Tint.colors.ink, size = 17.dp)
    }
}

/** Step 4: the count on an app's tile, and its words beside it. */
@Composable
internal fun NotificationsPicture() {
    val c = Tint.colors
    val p = c.hue(CHAT)
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(92.dp).clip(RoundedCornerShape(22.dp)).background(p.surface2).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Chat, tint = p.accent, size = 30.dp)
                Spacer(Modifier.weight(1f))
                CountBadge(2)
            }
            Text("Chat", style = Tint.type.rowStrong, color = p.ink, modifier = Modifier.padding(top = 26.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Message("Asha", "Lunch at one?", 0)
            Message("Ravi", "I'm outside", 1)
        }
    }
    Caption("The count is on the app. Hold it for the words.")
}

@Composable
private fun Message(who: String, what: String, index: Int) {
    Column(Modifier.appear(index + 1).fillMaxWidth().clip(Tint.shapes.small).background(Tint.colors.surface2).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(who, style = Tint.type.label)
        Text(what, style = Tint.type.caption, color = Tint.colors.ink2)
    }
}

/** The last step: a phone, and the swipe up that lands on Augur. */
@Composable
internal fun HomePicture() {
    val c = Tint.colors
    val drawn = rememberDrawn()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.size(132.dp, 212.dp).clip(RoundedCornerShape(26.dp)).background(c.bg).border(2.dp, c.line2, RoundedCornerShape(26.dp))
                .padding(12.dp).clearAndSetSemantics { },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.weight(1f).graphicsLayer {
                    alpha = drawn
                    translationY = (1 - drawn) * 48.dp.toPx()
                },
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.Bottom),
            ) {
                Row(Modifier.height(62.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Block(CHAT, Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Block(CALENDAR, Modifier.weight(1f).fillMaxWidth())
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Block(MUSIC, Modifier.weight(1f).fillMaxHeight())
                            Block(NOTES, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().clip(CircleShape).background(c.surface2).padding(5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(MAPS, CHAT, MUSIC, NOTES, CALENDAR).forEach { Box(Modifier.size(13.dp).clip(CircleShape).background(c.hue(it).mark)) }
                }
            }
            Icon(AugurIcons.Up, tint = c.ink2, size = 16.dp, modifier = Modifier.padding(top = 10.dp))
            Box(Modifier.padding(top = 4.dp).size(44.dp, 4.dp).clip(CircleShape).background(c.ink))
        }
        Text(
            "Swipe up from the bottom edge, in any app, and you land here.", style = Tint.type.caption, color = c.ink2,
            align = TextAlign.Center, modifier = Modifier.padding(top = 14.dp),
        )
    }
}

@Composable
private fun Block(hue: Float, modifier: Modifier) = Box(modifier.clip(RoundedCornerShape(9.dp)).background(Tint.colors.hue(hue).mark))
