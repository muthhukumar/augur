package com.muthukumar.augur.feature.settings

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Card
import com.muthukumar.augur.core.design.HomeTextChoice
import com.muthukumar.augur.core.design.HomeTheme
import com.muthukumar.augur.core.design.HomeTone
import com.muthukumar.augur.core.design.Label
import com.muthukumar.augur.engine.RhythmStyle
import com.muthukumar.augur.engine.RhythmWeek
import dev.tint.Blank
import dev.tint.Button
import dev.tint.ButtonKind
import dev.tint.Chevron
import dev.tint.Group
import dev.tint.HueMark
import dev.tint.InlineMessage
import dev.tint.ListRow
import dev.tint.MarkScene
import dev.tint.MessageKind
import dev.tint.Segmented
import dev.tint.Stage
import dev.tint.Switch
import dev.tint.Text
import dev.tint.Tint

internal class WallpaperActions(
    val onBack: () -> Unit = {},
    val onText: (HomeTextChoice) -> Unit = {},
    val onStyle: (RhythmStyle) -> Unit = {},
    val onRise: (Boolean) -> Unit = {},
    val onUseRhythm: () -> Unit = {},
    val onChoosePhoto: () -> Unit = {},
    val onPicture: (Picture) -> Unit = {},
    val onAndroidPicker: () -> Unit = {},
    val onSetPhoto: (CropRect, WallpaperTarget) -> Unit = { _, _ -> },
    val onClosePhoto: () -> Unit = {},
)

@Composable
internal fun WallpaperPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val now by vm.wallpaper.collectAsStateWithLifecycle()
    val choices by vm.wallpaperChoices.collectAsStateWithLifecycle()
    val photo by vm.photo.collectAsStateWithLifecycle()
    val learned by vm.learned.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.openPhoto(uri) }
    val week = remember(learned.learned) { learned.learned?.rhythm() }
    WallpaperContent(
        now, choices ?: WallpaperChoices(), week, HourOfWeek.of(System.currentTimeMillis(), vm.zone), photo, vm::picture,
        WallpaperActions(
            onBack, vm::setHomeText, vm::setRhythmStyle, vm::setRhythmRise,
            onUseRhythm = {
                val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, vm.rhythmWallpaper)
                if (!context.open(preview)) context.open(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            },
            onChoosePhoto = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onPicture = vm::openPicture,
            onAndroidPicker = { context.open(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Set wallpaper")) },
            onSetPhoto = vm::setPhoto,
            onClosePhoto = vm::closePhoto,
        ),
    )
}

/** [week] is null while it is being read; [hour] is now, counted from Monday 00:00. */
@Composable
internal fun WallpaperContent(now: WallpaperNow?, choices: WallpaperChoices, week: RhythmWeek?, hour: Int, photo: Photo?, small: suspend (Picture, Int) -> Bitmap, on: WallpaperActions) = SettingsFrame(
    "Wallpaper", on.onBack,
    overlay = { if (photo is Photo.Placing) PlacePhoto(photo, on.onSetPhoto, on.onClosePhoto) },
) {
    item("now") { NowCard(now, choices.text, on.onText) }
    item("pictures") {
        Column {
            Label("Augur's wallpapers")
            PictureRow(now?.picture, small, on.onPicture)
        }
    }
    item("rhythm") {
        Column {
            Label("Your week as a wallpaper")
            RhythmCard(now?.rhythm == true, choices, week, hour, on)
        }
    }
    item("photo") {
        Column {
            Label("A photo")
            PhotoCard(photo, on)
        }
    }
    item("android") {
        Group(Modifier.padding(top = 14.dp)) {
            ListRow("Android's wallpapers", subtitle = "The phone's own pictures and styles", subtitleLines = 3, trailing = { Chevron() }, onClick = on.onAndroidPicker)
        }
    }
}

@Composable
private fun NowCard(now: WallpaperNow?, text: HomeTextChoice, onText: (HomeTextChoice) -> Unit) = Card {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        HomeSample(now)
        Column(Modifier.weight(1f)) {
            Text("On home now", style = Tint.type.label, color = Tint.colors.ink2)
            Blank(now, "the wallpaper's colours", Modifier.padding(top = 4.dp).heightIn(min = 120.dp)) {
                Column {
                    Text(it.name, style = Tint.type.cardTitle)
                    Text(it.why, style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
    Text("Text on home", style = Tint.type.rowStrong, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
    Segmented(HomeTextChoice.entries.map { it.label }, text.ordinal, { onText(HomeTextChoice.entries[it]) })
}

/** Home in small: the wallpaper's colours, home's text over them, and the shade behind the bottom as strong as it is on home. */
@Composable
private fun HomeSample(now: WallpaperNow?) {
    val c = Tint.colors
    val shape = RoundedCornerShape(18.dp)
    val colors = now?.colors.orEmpty().map { Color(it) }
    val back = when (colors.size) {
        0 -> Brush.verticalGradient(listOf(c.surface2, c.surface2))
        1 -> Brush.verticalGradient(listOf(colors[0], colors[0]))
        else -> Brush.verticalGradient(colors)
    }
    Box(Modifier.size(84.dp, 152.dp).clip(shape).background(back).border(1.dp, c.line2, shape).clearAndSetSemantics {}) {
        if (now != null) HomeTheme(now.tone) {
            val ink = Tint.colors.ink
            Text("Aa", style = Tint.type.cardTitle, color = ink, modifier = Modifier.padding(start = 12.dp, top = 14.dp))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, now.tone.shade)))) {
                Row(Modifier.align(Alignment.BottomCenter).padding(top = 34.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    repeat(4) { Box(Modifier.size(9.dp).clip(CircleShape).background(ink)) }
                }
            }
        }
    }
}

private val HomeTone.shade: Color get() = (if (lightText) Color.Black else Color.White).copy(alpha = scrimAlpha)

@Composable
private fun RhythmCard(set: Boolean, choices: WallpaperChoices, week: RhythmWeek?, hour: Int, on: WallpaperActions) = Card {
    val c = Tint.colors
    RhythmPicture(week ?: RhythmWeek.EMPTY, choices.style, hour, Modifier.align(Alignment.CenterHorizontally).size(200.dp))
    Text(
        when {
            week == null -> "Reading your week"
            week.empty -> "It fills in as you use your phone: ${countWords(week.launches, "launch", "launches")} so far, and it takes ${RhythmWeek.MIN_LAUNCHES}."
            else -> "A line for each hour of your week, longer the more you open, with now marked. It's drawn again once an hour, only while you see it."
        },
        style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 12.dp, bottom = 14.dp),
    )
    Segmented(RhythmStyle.entries.map { it.label }, choices.style.ordinal, { on.onStyle(RhythmStyle.entries[it]) })
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Rise in", style = Tint.type.rowStrong)
            Text("The lines grow in each time home shows", style = Tint.type.caption, color = c.ink2)
        }
        Switch(choices.rise, on.onRise, label = "Rise in")
    }
    Button(if (set) "Set it again" else "Use this wallpaper", on.onUseRhythm, Modifier.fillMaxWidth(), kind = if (set) ButtonKind.Secondary else ButtonKind.Primary)
    Text(
        if (set) "It's on home now." else "Android shows it first; tap Set there.",
        style = Tint.type.caption, color = c.ink2, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp),
    )
}

@Composable
private fun PhotoCard(photo: Photo?, on: WallpaperActions) = Column {
    if (photo == Photo.Unreadable) InlineMessage(
        "Couldn't open that photo", "It may be damaged, or in a format Android can't read.", MessageKind.Error, Modifier.padding(bottom = 10.dp),
        action = "Choose another", onAction = on.onChoosePhoto, onDismiss = on.onClosePhoto,
    )
    Card {
        Stage(photo.takeIf { it == Photo.Opening }, rest = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    HueMark(320f, AugurIcons.Image)
                    Text("Pick one, place it on the screen, then set it on home, the lock screen or both.", style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.weight(1f))
                }
                Button("Choose a photo", on.onChoosePhoto, Modifier.fillMaxWidth().padding(top = 14.dp))
            }
        }) {
            MarkScene("Opening your photo", "Reading it at a size you can zoom into") { HueMark(320f, AugurIcons.Image, size = 52.dp) }
        }
    }
}
