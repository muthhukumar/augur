package com.muthukumar.augur.core.design

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/** Apps already known to have no clean sign, so their fallback is there on the first frame too. */
private val noSigns = HashSet<String>()

private class ShownSign(val bitmap: Bitmap?, val known: Boolean)

/** An app's sign in one [color]. [none] stands in for an app without a clean one. Nothing is drawn until it is known. */
@Composable
fun AppSign(key: String, size: Dp, color: Color, modifier: Modifier = Modifier, load: suspend (sizePx: Int) -> Bitmap?, none: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val memo = "sign:$key"
    var shown by remember(key, px) {
        val remembered = IconMemo.get(memo, px)
        mutableStateOf(ShownSign(remembered, remembered != null || key in noSigns))
    }
    LaunchedEffect(key, px) {
        val sign = load(px)
        if (sign != null) {
            IconMemo.put(memo, px, sign)
            noSigns.remove(key)
        } else {
            noSigns.add(key)
        }
        shown = ShownSign(sign, known = true)
    }
    val bitmap = shown.bitmap
    when {
        bitmap != null -> Image(
            bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = modifier.size(size),
            colorFilter = ColorFilter.tint(color),
        )
        !shown.known -> Box(modifier.size(size))
        else -> Box(modifier.size(size)) { none() }
    }
}
