package com.muthukumar.augur.core.design

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.scale
import dev.tint.Tint
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Icons already loaded once, so they are there on the first frame (search opening, a list scrolling back). Room for every
 * app at search's size: with less, opening search threw out the icons it was about to show.
 */
object IconMemo {
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun get(key: Any, px: Int): Bitmap? = cache.get("$key@$px")
    fun put(key: Any, px: Int, icon: Bitmap) { cache.put("$key@$px", icon) }
}

/**
 * An icon loaded off the main thread, with a soft placeholder until it arrives. A remembered one shows
 * at once and is still reloaded, so an updated icon replaces it. TalkBack reads what holds it.
 * [faded] takes the colour out of it and dims it, from 0 to 1: for an app that isn't meant to stand out.
 */
@Composable
fun AppIcon(key: Any, size: Dp, modifier: Modifier = Modifier, faded: () -> Float = { 0f }, load: suspend (sizePx: Int) -> Bitmap?) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState(IconMemo.get(key, px), key, px) {
        value = load(px)?.also { IconMemo.put(key, px, it); it.prepareToDraw() }
    }
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    if (image == null) { Box(modifier.size(size).clip(CircleShape).background(Tint.colors.surface2)); return }
    // Drawn with its own paint: a layer for each icon made a page of them slow.
    Box(modifier.size(size).drawBehind {
        val part = faded()
        val scale = min(this.size.width / image.width, this.size.height / image.height)
        val drawn = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
        drawImage(
            image, dstOffset = IntOffset(((this.size.width - drawn.width) / 2).roundToInt(), ((this.size.height - drawn.height) / 2).roundToInt()), dstSize = drawn, alpha = 1f - .58f * part,
            colorFilter = if (part == 0f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1f - part) }),
        )
    })
}

/** The hue an app's things are drawn in: its icon's own. */
object AppHue {
    private val known = HashMap<String, Float>()

    /** Null while unknown; [NONE] for a grey icon. */
    @Synchronized fun get(key: String): Float? = known[key]
    @Synchronized private fun put(key: String, hue: Float) { known[key] = hue }

    /** A black, white or grey icon has no hue. */
    const val NONE = -1f

    suspend fun of(key: String, icon: suspend (sizePx: Int) -> Bitmap?): Float? = get(key) ?: withContext(Dispatchers.Default) {
        val small = icon(SIZE * 2)?.scale(SIZE, SIZE)?.copy(Bitmap.Config.ARGB_8888, false) ?: return@withContext null
        val pixels = IntArray(SIZE * SIZE).also { small.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
        dominant(pixels).also { put(key, it) }
    }

    /**
     * The hue most of [pixels] (ARGB) share, on the OKLCH wheel Tint's colours come from. Vivid pixels
     * count for more: an icon's colour is its mark, not the shadow on its background.
     */
    fun dominant(pixels: IntArray): Float {
        val bins = FloatArray(BINS)
        var seen = 0
        for (p in pixels) {
            if (p ushr 24 < 128) continue
            seen++
            val r = linear(p shr 16 and 0xff); val g = linear(p shr 8 and 0xff); val b = linear(p and 0xff)
            val l = cbrt(.4122215f * r + .5363325f * g + .0514460f * b)
            val m = cbrt(.2119035f * r + .6806995f * g + .1073970f * b)
            val s = cbrt(.0883025f * r + .2817188f * g + .6299787f * b)
            val oa = 1.9779985f * l - 2.4285922f * m + .4505937f * s
            val ob = .0259040f * l + .7827718f * m - .8086758f * s
            val chroma = hypot(oa, ob)
            if (chroma < GREY) continue
            val hue = (Math.toDegrees(atan2(ob, oa).toDouble()).toFloat() + 360f) % 360f
            bins[(hue / 360f * BINS).toInt() % BINS] += chroma
        }
        if (seen == 0 || bins.sum() / seen < GREY / 2) return NONE
        val best = bins.indices.maxBy { bins[(it + BINS - 1) % BINS] + 2 * bins[it] + bins[(it + 1) % BINS] }
        return (best + .5f) * 360f / BINS
    }

    private fun linear(c: Int): Float = (c / 255f).let { if (it <= .04045f) it / 12.92f else Math.pow(((it + .055f) / 1.055f).toDouble(), 2.4).toFloat() }

    private const val SIZE = 24
    private const val BINS = 36
    private const val GREY = .035f
}

/** [key]'s hue, or null while its icon loads and when the icon is grey. */
@Composable
fun rememberAppHue(key: String, icon: suspend (sizePx: Int) -> Bitmap?): Float? {
    val hue by produceState(AppHue.get(key), key) { value = AppHue.of(key, icon) }
    return hue?.takeIf { it != AppHue.NONE }
}
