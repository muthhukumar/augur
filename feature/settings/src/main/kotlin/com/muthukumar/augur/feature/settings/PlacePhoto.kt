package com.muthukumar.augur.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.rememberAugurHaptics
import dev.tint.Button
import dev.tint.ButtonKind
import dev.tint.HueMark
import dev.tint.MarkScene
import dev.tint.Segmented
import dev.tint.Stage
import dev.tint.Text
import dev.tint.Tint
import kotlin.math.roundToInt

/** Places a photo behind home: the frame is the whole screen, so what shows here is what home or the lock screen will show. */
@Composable
internal fun PlacePhoto(photo: Photo.Placing, onSet: (CropRect, WallpaperTarget) -> Unit, onClose: () -> Unit) {
    val c = Tint.colors
    val haptics = rememberAugurHaptics()
    val image = remember(photo.image) { photo.image.asImageBitmap() }
    val (bw, bh) = photo.image.width to photo.image.height
    var frame by remember { mutableStateOf(IntSize.Zero) }
    var view by remember(photo.image) { mutableStateOf<CropView?>(null) }
    var target by rememberSaveable { mutableIntStateOf(WallpaperTarget.BOTH.ordinal) }
    val setting = photo.setting
    BackHandler { if (setting == null) onClose() }
    LaunchedEffect(photo.refused) { if (photo.refused) haptics.reject() }
    Box(
        Modifier.fillMaxSize().background(c.bg).clipToBounds()
            .onSizeChanged {
                frame = it
                if (it.width > 0) view = CropMath.initial(bw, bh, it.width.toFloat(), it.height.toFloat())
            }
            .pointerInput(photo.image, setting == null) {
                if (setting == null) detectTransformGestures { centre, pan, zoom, _ ->
                    view = view?.let { CropMath.transform(it, bw, bh, frame.width.toFloat(), frame.height.toFloat(), zoom, pan.x, pan.y, centre.x, centre.y) }
                }
            }
            .semantics { contentDescription = "${photo.picture?.label ?: "Your photo"} as the wallpaper. Pinch to zoom, drag to move." },
    ) {
        view?.let { v ->
            Canvas(Modifier.fillMaxSize()) {
                drawImage(image, dstOffset = IntOffset(v.x.roundToInt(), v.y.roundToInt()), dstSize = IntSize((bw * v.scale).roundToInt(), (bh * v.scale).roundToInt()))
            }
        }
        Text(
            "Drag to move, pinch to zoom", style = Tint.type.label, color = c.ink, align = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp)
                .clip(Tint.shapes.button).background(c.elevated).padding(horizontal = 14.dp, vertical = 8.dp),
        )
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(8.dp).fillMaxWidth().clip(Tint.shapes.card).background(c.elevated).pointerInput(Unit) {}.padding(18.dp)) {
            Stage(setting, rest = {
                Column {
                    Text("Set it on", style = Tint.type.rowStrong)
                    Segmented(WallpaperTarget.entries.map { it.label }, target, { target = it }, Modifier.padding(top = 10.dp, bottom = 14.dp))
                    if (photo.refused) Text(
                        "Android didn't take it. Try again, or set it on one screen at a time.",
                        style = Tint.type.caption, color = c.error, modifier = Modifier.padding(bottom = 12.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button("Cancel", onClose, Modifier.weight(1f), kind = ButtonKind.Secondary)
                        Button("Set", { view?.let { onSet(CropMath.visible(it, bw, bh, frame.width.toFloat(), frame.height.toFloat()), WallpaperTarget.entries[target]) } }, Modifier.weight(1f))
                    }
                }
            }) { s ->
                MarkScene("Setting it on ${s.target.words}", "Android is saving the %,d by %,d part you placed".format(s.width, s.height)) { HueMark(320f, AugurIcons.Image, size = 48.dp) }
            }
        }
    }
}
