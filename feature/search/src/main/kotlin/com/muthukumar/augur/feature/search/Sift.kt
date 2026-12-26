package com.muthukumar.augur.feature.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileNeed
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.design.AppIcon
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.Text
import dev.tint.Tint
import dev.tint.pressable
import java.math.BigDecimal
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The line of actions, and the space between it and the apps above. */
private const val ACTIONS = 44f
private const val BASE = ACTIONS + 20f
private const val TOP = 6f
/** How much is left of the other apps while a letter is held. */
private const val OTHERS = .2f
/** How fast words go that come again at another place. */
private const val HUSH_MS = 70
/** Every picture is drawn at its largest size once, and scaled from there. */
internal val PICTURE = ResultPlan.BEST.dp

/** A thing on the page as it looks: an app or somebody from the field, or a [result]. Where it stands is no part of it, so moving draws nothing anew. */
@Immutable
private data class Seen(val app: AppEntry?, val person: ShortcutEntry?, val result: SearchResult?, val part: Part)

/** [seen] and its [spot]; [index] is the app's place A–Z, -1 for anything else. */
private class Thing(val key: String, app: AppEntry? = null, person: ShortcutEntry? = null, result: SearchResult? = null, val spot: Spot, val here: Boolean = true, val index: Int = -1, seen: Seen? = null) {
    val seen = seen ?: Seen(app, person, result, spot.part)
    fun leaves() = Thing(key, spot = spot, here = false, index = index, seen = seen)
}

private fun Spot.at() = At(x, y, size, if (part == Part.FIELD) 0f else 1f)
/** Where it appears from when it isn't there yet. */
private fun Spot.near() = at().let { if (part == Part.FIELD) it.fallen() else it.smaller() }

/** What he can do here. One object for as long as the page is open. */
@Stable
internal class SiftTouch(
    val app: (AppEntry, Rect?) -> Unit,
    val person: (ShortcutEntry, Rect?) -> Unit,
    val tile: (Tile) -> Unit,
    val act: (SearchResult, Rect?) -> Unit,
    val reach: (Reach, String) -> Unit,
    val hold: (AppEntry, Rect?) -> Unit,
)

/** Keeps the results that have just gone until they are out of sight. */
private class Leaving {
    private var last = emptyList<Thing>()
    private val going = LinkedHashMap<String, Thing>()

    fun with(now: List<Thing>): List<Thing> {
        for (t in last) going[t.key] = t.leaves()
        for (t in now) going -= t.key
        last = now
        return now + going.values
    }

    /** Lets go of those that are [gone]; true when there were any. */
    fun sweep(gone: (String) -> Boolean): Boolean = going.keys.removeAll(gone)
}

/**
 * The search page. All his apps are there at once, as icons over the wallpaper. As he types, the ones that don't match
 * fall away and the rest come down to the text field and grow; what his own apps found comes out of their icons. The
 * best result is always right above the text field. There are no boxes and no second page: a thing keeps its picture
 * and only its place and size change, so he can follow it. Only what he sees moves: a result that doesn't match any more
 * fades where it stands, and one that wasn't there appears in its place. [nothing] says that nothing matches.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Sift(
    query: String,
    results: List<SearchResult>?,
    nothing: Boolean,
    apps: List<AppEntry>,
    people: List<ShortcutEntry>?,
    tiles: Map<Tile, TileState>,
    waiting: Map<String, List<Note>>,
    lastOpened: Map<String, Long>?,
    now: Long,
    icons: SearchIcons,
    copied: BigDecimal?,
    best: Bounds,
    touch: SiftTouch,
) = Box(Modifier.fillMaxSize().clipToBounds()) {
    val density = LocalDensity.current
    val motion = Tint.motion
    val typing = results != null
    val window = LocalWindowInfo.current.containerSize
    val room = remember { Room(window) }
    LaunchedEffect(room) { delay(Room.WAIT_MS); room.waited() }
    val width by remember(room, density) { derivedStateOf { room.now.width / density.density } }
    fun high(px: Int) = px / density.density - BASE - TOP
    val az = remember(apps) { AzList(apps) }
    val hasPeople = people == null || people.isNotEmpty()
    val fits by remember(az, hasPeople, density) { derivedStateOf { FieldPlan(az.apps.size, hasPeople, width, high(room.tight)).fits } }
    val field = remember(az, hasPeople, width, fits) { FieldPlan(az.apps.size, hasPeople, width, if (fits) Float.MAX_VALUE else 0f) }
    val plan = remember(results, width) { ResultPlan(results.orEmpty(), width) }

    // How far he scrolled: the field down from its top, the results up from the best one, which every letter starts from again.
    var down by remember { mutableFloatStateOf(0f) }
    var up by remember(query) { mutableFloatStateOf(0f) }
    fun mostDown(height: Int = room.now.height) = (field.high - high(height)).coerceAtLeast(0f)
    fun mostUp() = (plan.high + TOP - room.now.height / density.density).coerceAtLeast(0f)
    val source = remember { MutableInteractionSource() }
    HideKeyboardOnDrag(source)
    val scroll = rememberScrollableState { px ->
        val by = px / density.density
        if (typing) { val to = (up + by).coerceIn(0f, mostUp()); ((to - up) * density.density).also { up = to } }
        else { val at = down.coerceAtMost(mostDown()); val to = (at - by).coerceIn(0f, mostDown()); ((at - to) * density.density).also { down = to } }
    }

    // The lines of the field that can be seen, and a few around them; the rest isn't there.
    val lines by remember(field) {
        derivedStateOf {
            val first = (down.coerceAtMost(mostDown(room.soon)) / FieldPlan.PITCH).toInt() - 2
            if (fits) 0..Int.MAX_VALUE else first..first + (high(room.soon) / FieldPlan.PITCH).toInt() + 5
        }
    }
    val leaving = remember { Leaving() }
    var gone by remember { mutableIntStateOf(0) }
    val things = remember(field, plan, az, people, lines, typing, gone) {
        val found = results.orEmpty().associateBy { it.key }
        val out = ArrayList<Thing>()
        if (hasPeople && 0 in lines) people?.forEachIndexed { i, p -> out += Thing("person:${p.key}", person = p, spot = field.person(i), here = !typing) }
        az.apps.forEachIndexed { i, app ->
            val key = "app:${app.key}"
            val result = found[key]
            if (result != null || field.line(i) in lines) out += Thing(key, app, result = result, spot = if (result != null) plan.spots.getValue(key) else field.app(i), here = !typing || result != null, index = i)
        }
        out + leaving.with(results.orEmpty().filter { it !is SearchResult.App }.map { Thing(it.key, result = it, spot = plan.spots.getValue(it.key)) })
    }

    // Where things are right now, so that what an app found can come out of it.
    val pieces = remember { HashMap<String, Piece>() }
    val drift = remember(motion) { Drift(motion.pageStiffness) }
    LaunchedEffect(things, drift) {
        for (t in things) {
            val to = t.spot.at()
            val piece = pieces[t.key] ?: continue
            if (t.here) piece.come(to, near = t.spot.near()) else piece.leave(to)
        }
        drift.run(pieces.values) { if (leaving.sweep { pieces[it]?.gone != false }) gone++ }
    }
    val pointed = remember { mutableStateOf<Int?>(null) }
    val open by animateFloatAsState(if (typing) 1f else 0f, motion.page(), label = "open")
    val ime = WindowInsets.ime
    val target = WindowInsets.imeAnimationTarget
    val bar = WindowInsets.navigationBars
    Layout(
        content = {
            for (t in things) key(t.key) {
                val seen = t.seen
                val piece = remember {
                    // A result comes out of the icon of the app that found it, while that can be seen.
                    val icon = (seen.result as? SearchResult.Found)?.let { pieces["app:${it.app.key}"] }?.takeIf { it.there > .5f }
                    val inField = seen.result == null
                    Piece(icon?.at ?: if (inField) t.spot.at() else t.spot.near(), if (inField && t.here) 1f else 0f, t.here).also { pieces[t.key] = it }
                }
                DisposableEffect(piece) { onDispose { if (pieces[t.key] === piece) pieces -= t.key } }
                val dim = remember(az, t.index, typing) {
                    val letter = if (t.index >= 0 && !typing) az.letterAt(t.index) else null
                    derivedStateOf { letter != null && pointed.value.let { it != null && it != letter } }
                }
                ThingOnPage(
                    seen, piece, Modifier.layoutId(piece), dim, tiles, waiting, dust = seen.app?.let { lastOpened?.get(it.pkg) }?.let { dust(it, now) } ?: 0f, icons, copied, width,
                    if (seen.part == Part.BEST) best else remember { Bounds() }, touch,
                )
            }
        },
        modifier = Modifier.fillMaxSize().onSizeChanged { room.sized(it, ime.getBottom(density), target.getBottom(density), bar.getBottom(density)) }
            // Apps that scroll go under the actions, not behind them.
            .drawWithContent { clipRect(bottom = if (fits) size.height else size.height - (BASE - 8f).dp.toPx() * (1f - open)) { this@drawWithContent.drawContent() } }
            .scrollable(scroll, Orientation.Vertical, interactionSource = source)
            .testTag("sift"),
    ) { parts, c ->
        val placed = parts.map { it.measure(Constraints(maxWidth = c.maxWidth)) }
        layout(c.maxWidth, c.maxHeight) {
            val h = c.maxHeight / density.density
            val spare = h - BASE - TOP - field.high
            things.forEachIndexed { i, t ->
                val piece = parts[i].layoutId as Piece
                if (piece.gone) return@forEachIndexed
                placed[i].placeWithLayer(0, 0, zIndex = if (t.here) 1f else 0f) {
                    val fieldTop = TOP + spare.coerceAtLeast(0f) - if (fits) 0f else down.coerceAtMost((-spare).coerceAtLeast(0f))
                    piece.frame
                    translationX = (piece.x * density.density).roundToInt().toFloat()
                    translationY = ((lerp(fieldTop, h + up, piece.among) + piece.y) * density.density).roundToInt().toFloat()
                    alpha = piece.there
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
            }
        }
    }

    AnimatedVisibility(nothing, Modifier.align(Alignment.BottomStart).padding(start = SIDE.dp, end = SIDE.dp, bottom = plan.high.dp), enter = fadeIn(motion.page()), exit = fadeOut(motion.page())) {
        Text("Nothing on this phone matches “$query”", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Tint.colors.ink2)
    }
    AnimatedVisibility(!typing, Modifier.align(Alignment.BottomCenter), enter = fadeIn(motion.page()), exit = fadeOut(motion.page())) { Actions(tiles, touch.tile, gap = ((width - 2 * SIDE - 6 * ACTIONS) / 5).dp) }
    val keyboard = LocalSoftwareKeyboardController.current
    if (!typing && !fits && az.letters.size > 1) {
        val here by remember(az, field) { derivedStateOf { az.letterAt(((down.coerceAtMost(mostDown()) / FieldPlan.PITCH).roundToInt() * field.columns).coerceAtMost(az.apps.lastIndex)) } }
        LetterColumn(
            az.letters, here, pointed,
            onStart = { keyboard?.hide() },
            onLetter = { down = (field.line(az.starts[it]) * FieldPlan.PITCH).coerceAtMost(mostDown()) },
            modifier = Modifier.align(Alignment.TopEnd).padding(bottom = BASE.dp),
        )
    }
}

/** A picture with its words. Both follow [piece] in their layers alone. */
@Composable
private fun ThingOnPage(
    t: Seen, piece: Piece, modifier: Modifier, dim: State<Boolean>, tiles: Map<Tile, TileState>, waiting: Map<String, List<Note>>, dust: Float, icons: SearchIcons, copied: BigDecimal?, width: Float,
    bounds: Bounds, touch: SiftTouch,
) {
    val motion = Tint.motion
    val part = t.part
    val look = t.result?.let { look(it, tiles, copied) }
    // The words stay as they were while they fade out: after the thing has gone back to the field, or before they come
    // again at another place, beside it instead of under it.
    val said = remember { arrayOfNulls<Pair<Look, Part>>(1) }
    var again by remember { mutableIntStateOf(0) }
    val (words, spoken) = remember(look, part, again) {
        if (look != null && said[0].let { it == null || it.second == part }) said[0] = look to part
        said[0] ?: (null to part)
    }
    val speaks = remember { Animatable(0f) }
    LaunchedEffect(look != null, part) {
        if (look == null) { speaks.animateTo(0f, motion.page()); return@LaunchedEffect }
        if (spoken != part) { speaks.animateTo(0f, tween(HUSH_MS)); said[0] = look to part; again++ }
        speaks.animateTo(1f, motion.page())
    }
    val heard by remember { derivedStateOf { speaks.value > 0f } }
    val shade = animateFloatAsState(dust.takeIf { part == Part.FIELD } ?: 0f, motion.page(), label = "dust")
    val lit = animateFloatAsState(if (dim.value) OTHERS else 1f, motion.page(), label = "lit")
    val name = t.app?.label ?: t.person?.let { "${it.label}, ${it.appLabel}" }
    val act = {
        when {
            !piece.here -> Unit // on its way out
            t.result != null -> touch.act(t.result, bounds.now())
            t.app != null -> touch.app(t.app, bounds.now())
            t.person != null -> touch.person(t.person, bounds.now())
        }
    }
    Layout(
        content = {
            Picture(t, words, waiting, icons, Modifier.layoutId("picture").then(bounds.track)) { shade.value }
            if (words != null) Words(words, spoken, Modifier.layoutId("words"))
            t.result?.let { r -> if (part != Part.BESIDE) Beside(r, words!!.title, touch.reach, Modifier.layoutId("more")) }
        },
        modifier = modifier
            .then(tagOf(t.result)?.let { Modifier.testTag(it) } ?: Modifier)
            .pressable(scale = if (part == Part.FIELD || part == Part.BESIDE) .92f else .98f, onLongClick = t.app?.let { { if (piece.here) touch.hold(it, bounds.now()) } }, onClick = act)
            .then(if (part == Part.FIELD && name != null) Modifier.semantics { contentDescription = name } else Modifier),
    ) { parts, _ ->
        val size = part.size.dp.roundToPx()
        val picture = parts.first { it.layoutId == "picture" }.measure(Constraints.fixed(PICTURE.roundToPx(), PICTURE.roundToPx()))
        val wide = part == Part.BEST || part == Part.ROW
        val gap = 14.dp.roundToPx()
        val all = if (wide) (width - part.edge - 8f).dp.roundToPx() else size
        val more = parts.firstOrNull { it.layoutId == "more" }?.measure(Constraints())
        val told = parts.firstOrNull { it.layoutId == "words" }?.measure(
            Constraints(
                maxWidth = when {
                    spoken == Part.BESIDE -> ((width - 2 * SIDE) / ResultPlan.BESIDES - 4f).dp.roundToPx()
                    else -> ((width - spoken.edge - spoken.size - 8f).dp.roundToPx() - gap - (more?.width?.plus(gap / 2) ?: 0)).coerceAtLeast(0)
                },
            ),
        )
        layout(all, if (part == Part.BESIDE) size + ResultPlan.NAME.dp.roundToPx() else size) {
            fun GraphicsLayerScope.current(): Float { piece.frame; return piece.size.dp.toPx() }
            picture.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = current() / picture.width; scaleY = scaleX
                alpha = lit.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            if (told != null && heard) told.placeWithLayer(0, 0) {
                val across = current()
                translationX = (if (spoken == Part.BESIDE) (across - told.width) / 2 else across + gap).roundToInt().toFloat()
                translationY = (if (spoken == Part.BESIDE) across + 5.dp.toPx() else (across - told.height) / 2).roundToInt().toFloat()
                alpha = speaks.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            more?.placeWithLayer(all - more.width, (size - more.height) / 2) { alpha = speaks.value }
        }
    }
}

@Composable
private fun Words(look: Look, part: Part, modifier: Modifier) {
    val c = Tint.colors
    if (part == Part.BESIDE) { Text(look.title, modifier, Tint.type.caption, c.ink, maxLines = 1, align = TextAlign.Center); return }
    val isBest = part == Part.BEST
    Column(modifier) {
        Text(look.title, style = if (isBest) Tint.type.sectionTitle else Tint.type.rowStrong, color = c.ink, maxLines = if (isBest) 2 else 1)
        val says = if (isBest) look.act ?: look.detail else look.detail
        if (says != null) Text(says, Modifier.padding(top = 2.dp).then(if (isBest) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier), Tint.type.caption, c.ink2, maxLines = 1)
    }
}

/** What stands at the end of a result: the other way to reach someone, or that his finger is asked for. */
@Composable
private fun Beside(result: SearchResult, name: String, onReach: (Reach, String) -> Unit, modifier: Modifier) {
    val reach = reachable(result)
    if (reach != null) {
        val other = if (reach.first == Reach.CALL) Reach.MESSAGE else Reach.CALL
        IconButton(other.icon, "${other.verb} $name", { onReach(other, reach.second) }, modifier, tint = Tint.colors.ink2)
    } else if (result is SearchResult.Locked) Box(modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.Fingerprint, tint = Tint.colors.ink, size = 30.dp) }
}

/** An app's icon, somebody's face, or what kind of thing it is. */
@Composable
private fun Picture(t: Seen, look: Look?, waiting: Map<String, List<Note>>, icons: SearchIcons, modifier: Modifier, dust: () -> Float) = Box(modifier) {
    val result = t.result
    val app = t.app ?: (result as? SearchResult.Found)?.app ?: (result as? SearchResult.Locked)?.app
    val person = t.person ?: (result as? SearchResult.Shortcut)?.shortcut
    when {
        app != null -> AppFace(app, PICTURE, waiting, icons, dust, waits = t.app != null)
        person != null -> AppIcon(person.key, PICTURE) { icons.shortcut(person, it) }
        result is SearchResult.Person -> ContactFace(result.contact, icons, PICTURE)
        look != null -> Round(look.on, Modifier.fillMaxSize()) { ink -> look.icon?.let { Icon(it, tint = ink, size = PICTURE * .42f) } }
    }
}

/** Everything Augur can do, on one line; the ones that still need a permission last. One is lit while its thing is on. */
@Composable
private fun Actions(tiles: Map<Tile, TileState>, onTile: (Tile) -> Unit, gap: Dp) {
    val states = remember(tiles) {
        (USUAL + Tile.entries).distinct().map { it to (tiles[it] ?: TileState(it)) }.filter { it.second.need != TileNeed.NO_FLASH }.sortedBy { it.second.need != null }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = SIDE.dp, end = SIDE.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        for ((tile, state) in states) key(tile) {
            Round(
                state.on == true,
                Modifier.size(ACTIONS.dp).pressable(scale = .92f, onLongClick = {}, onClick = { onTile(tile) }).semantics { contentDescription = "${tile.label}, ${state.words()}" },
            ) { Icon(tile.icon(), tint = it, size = 20.dp) }
        }
    }
}

private val USUAL = listOf(Tile.TIMER, Tile.ALARM, Tile.FLASHLIGHT, Tile.CAPTURE, Tile.DND, Tile.LOCK)

@Composable
private fun Round(on: Boolean, modifier: Modifier, icon: @Composable (ink: Color) -> Unit) {
    val c = Tint.colors
    val ground by animateColorAsState(if (on) c.accent else c.ink.copy(alpha = .14f), Tint.motion.page(), label = "round")
    Box(modifier.clip(CircleShape).background(ground), contentAlignment = Alignment.Center) { icon(if (on) c.onAccent else c.ink) }
}

private fun tagOf(result: SearchResult?): String? = when (result) {
    is SearchResult.Found -> "found:${result.app.pkg}:${result.find.id}"
    is SearchResult.Locked -> "locked:${result.app.pkg}"
    else -> null
}
