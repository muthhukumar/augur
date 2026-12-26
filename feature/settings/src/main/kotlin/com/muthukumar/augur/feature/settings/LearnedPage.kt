package com.muthukumar.augur.feature.settings

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.DayReady
import com.muthukumar.augur.core.context.Learned
import com.muthukumar.augur.core.context.WeekHour
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Card
import com.muthukumar.augur.core.design.Label
import com.muthukumar.augur.core.design.rememberAppHue
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.engine.Clue
import com.muthukumar.augur.engine.RowConfig
import dev.tint.Blank
import dev.tint.HueMark
import dev.tint.Icons
import dev.tint.InlineMessage
import dev.tint.MessageKind
import dev.tint.RollingText
import dev.tint.Text
import dev.tint.TextButton
import dev.tint.ThinSlider
import dev.tint.Tint
import kotlin.math.roundToInt

/** Everything the page shows; what is null is still being read. */
internal class LearnedUi(
    val read: LearnedRead,
    val apps: List<AppEntry>,
    val icon: suspend (AppEntry, Int) -> Bitmap?,
    val check: CheckWords?,
    val learning: LearnRun?,
    val steadiness: Double?,
)

@Composable
internal fun LearnedPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val read by vm.learned.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val check by vm.check.collectAsStateWithLifecycle()
    val learning by vm.learning.collectAsStateWithLifecycle()
    val steadiness by vm.steadiness.collectAsStateWithLifecycle()
    LearnedContent(LearnedUi(read, apps, vm::icon, check, learning, steadiness), onBack, vm::refreshLearned, vm::learnNow, vm::learningSeen, vm::setSteadiness)
}

@Composable
internal fun LearnedContent(
    ui: LearnedUi,
    onBack: () -> Unit = {},
    onReadAgain: () -> Unit = {},
    onLearn: () -> Unit = {},
    onLearnSeen: (LearnRun) -> Unit = {},
    onSteadiness: (Double) -> Unit = {},
) = SettingsFrame("What Augur learned", onBack) {
    val learned = ui.read.learned
    if (ui.read.problem != null) item("problem") {
        InlineMessage(
            "Couldn't read your launches", ui.read.problem, MessageKind.Error, Modifier.padding(bottom = 14.dp), action = "Read again", onAction = onReadAgain,
        )
    }
    if (learned == null) {
        if (ui.read.problem == null) item("reading") { Card { Blank(null as String?, "your last 28 days", Modifier.heightIn(min = 220.dp)) {} } }
    } else {
        item("days") { if (learned.enoughDays) DaysCard(learned.days) else NeedsDays("How often it was ready", learned.launches) }
        item("week") {
            Column {
                Label("Your week")
                if (learned.enoughWeek) WeekCard(learned.week, ui.apps, ui.icon) else NeedsDays("What you open when", learned.launches)
            }
        }
        item("clues") {
            Column {
                Label("What it goes by")
                CluesCard(learned)
            }
        }
    }
    item("learning") {
        Column {
            Label("Learning")
            LearningCard(ui.check, ui.learning, learned, onLearn, onLearnSeen)
        }
    }
    if (ui.steadiness != null) item("steadiness") {
        Column {
            Label("How easily the apps change")
            SteadinessCard(ui.steadiness, onSteadiness)
        }
    }
}

/** An honest gap: what will be here, and how far along it is. */
@Composable
private fun NeedsDays(what: String, launches: Int) = Card {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        HueMark(Tint.colors.userHue, Icons.Clock)
        Column(Modifier.weight(1f)) {
            Text(what, style = Tint.type.label, color = Tint.colors.ink2)
            Text("Needs a few days", style = Tint.type.rowStrong, modifier = Modifier.padding(top = 2.dp))
            Text(needsDaysWords(launches), style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun DaysCard(days: List<DayReady>) = Card {
    val c = Tint.colors
    val haptics = rememberAugurHaptics()
    // By date, so a day read before midnight is still that day after it.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val at = days.indexOfFirst { it.date.toString() == picked }.takeIf { it >= 0 }
    val day = at?.let(days::get)
    val week = days.lastWeek()
    fun words(d: DayReady) = if (d.wanted == 0) "None" else "${d.ready} of ${d.wanted}"
    Text(day?.let { dayWords(it.date) } ?: "Last 7 days", style = Tint.type.label, color = c.ink2)
    RollingText(day?.let(::words) ?: if (week.wanted == 0) "None" else week.words, Modifier.padding(top = 4.dp), Tint.type.pageTitle)
    Text(
        when {
            day == null -> readyCaption(week)
            day.wanted == 0 -> "You didn't look for an app on home that day."
            else -> "apps you looked for on home were already in front of you"
        },
        style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 18.dp),
    )
    DayColumns(
        days,
        Modifier.fillMaxWidth().height(120.dp).readUnderFinger(
            "The last 28 days", days.size, at, describe = { "${dayWords(days[it].date)}: ${words(days[it])}" }, at = { x, _ -> (x * days.size).toInt() },
        ) { i, tapped ->
            val next = days[i].date.toString()
            if (next != picked) haptics.tick()
            // A second tap on a day goes back to the week.
            picked = if (tapped && next == picked) null else next
        },
        selected = at,
    )
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(dayWords(days.first().date).substringAfter(' '), style = Tint.type.label, color = c.ink3, modifier = Modifier.weight(1f))
        Text("Today", style = Tint.type.label, color = c.ink3)
    }
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Key(c.hue(c.userHue).accent, "Already in front of you")
        Key(c.surface3, "You had to search or scroll for it")
    }
    Text("Touch a day to read it.", style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun Key(color: Color, text: String) = Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(color))
    Text(text, style = Tint.type.caption, color = Tint.colors.ink2)
}

@Composable
private fun WeekCard(week: List<WeekHour>, apps: List<AppEntry>, icon: suspend (AppEntry, Int) -> Bitmap?) = Card {
    val haptics = rememberAugurHaptics()
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    val byPkg = apps.associateBy { it.pkg }
    val hues = HashMap<String, Float?>()
    week.mapNotNull { it.pkg }.distinct().forEach { pkg ->
        val app = byPkg[pkg]
        if (app != null) key(pkg) { hues[pkg] = rememberAppHue(app.key) { icon(app, it) } }
    }
    fun detail(hour: Int) = hourDetail(week[hour], week[hour].pkg?.let { byPkg[it]?.label })
    val hour = picked ?: week.busiest() ?: 0
    val app = week[hour].pkg?.let(byPkg::get)
    Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (app != null) key(app.key) { AppIcon(app.key, 36.dp) { icon(app, it) } } else HueMark(Tint.colors.userHue, Icons.Clock, size = 36.dp)
        Column(Modifier.weight(1f)) {
            Text(if (picked == null) "Busiest: ${hourWords(hour)}" else hourWords(hour), style = Tint.type.rowStrong)
            Text(detail(hour), style = Tint.type.caption, color = Tint.colors.ink2)
        }
    }
    WeekMap(week, hues::get, picked, { "${hourWords(it)}: ${detail(it)}" }, onRead = { if (it != picked) haptics.tick(); picked = it }, modifier = Modifier.padding(top = 14.dp))
    Text(
        "Each hour has the colour of the app you open most in it, stronger the more you open. From the last 8 weeks. Touch it, or drag sideways, to read an hour.",
        style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 12.dp),
    )
}

private val Clue.words: String
    get() = when (this) {
        Clue.HABIT -> "How you use it"
        Clue.BEFORE -> "What you just did"
        Clue.TIME -> "The time of day"
        Clue.PLACE -> "Where you are"
    }

@Composable
private fun CluesCard(learned: Learned) {
    val shares = clueShares(learned.clues)
    if (shares.isEmpty()) return NeedsDays("What gives your next app away", learned.launches)
    Card {
        val c = Tint.colors
        ClueBar(shares, Modifier.fillMaxWidth().height(36.dp))
        Column(Modifier.padding(top = 10.dp)) {
            shares.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(c.hue(s.clue.hue).mark))
                    Text(s.clue.words, style = Tint.type.row, modifier = Modifier.weight(1f))
                    Text("${s.percent}%", style = Tint.type.rowStrong)
                }
            }
        }
        Text(
            "How much each one pointed at the app you wanted, over the last ${countWords(learned.clueLaunches, "app", "apps")} you looked for on home.",
            style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

private const val STEADIEST = 3.0

@Composable
private fun SteadinessCard(value: Double, onChange: (Double) -> Unit) = Card {
    val c = Tint.colors
    val usual = RowConfig().stickiness
    PlaceBars(value, STEADIEST)
    Text(steadyWords(value), style = Tint.type.row, modifier = Modifier.padding(top = 16.dp))
    ThinSlider(
        value.toFloat(), { onChange((it * 10).roundToInt() / 10.0) }, 1f..STEADIEST.toFloat(), Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        step = .1f, label = "How sure another app must be to take a place in the row",
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Changes easily", style = Tint.type.label, color = c.ink2)
        Text("Stays put", style = Tint.type.label, color = c.ink2)
    }
    if (value != usual) TextButton("Back to the usual $usual", { onChange(usual) }, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
}
