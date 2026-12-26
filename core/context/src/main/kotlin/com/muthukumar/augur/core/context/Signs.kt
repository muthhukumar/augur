package com.muthukumar.augur.core.context

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import kotlin.math.cbrt
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** An app's sign: the mark of its icon, taken out as one shape with alpha. */
internal object SignMaker {
    const val SIZE = 192
    private const val EXTRA = SIZE * 18 / 72
    private const val LOW = .10f
    private const val HIGH = .28f
    private const val SECOND = .25f
    private const val BIN = .06f
    private const val BINS = 17

    /**
     * The app's sign as white with alpha, [sizePx] square, trimmed and centred, or null when the
     * icon has no clean one.
     */
    fun sign(drawable: Drawable, sizePx: Int): Bitmap? {
        if (sizePx <= 0) return null
        val mask = when (drawable) {
            is AdaptiveIconDrawable -> adaptive(drawable)
            else -> flat(whole(drawable), SIZE)
        } ?: return null
        return Bitmap.createBitmap(frame(mask, SIZE, sizePx), sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }

    private fun adaptive(icon: AdaptiveIconDrawable): FloatArray? {
        icon.monochrome?.let { mono -> monochrome(layer(mono), SIZE)?.let { return it } }
        val fg = icon.foreground
        if (fg != null) {
            val pixels = layer(fg)
            if (coverage(pixels, SIZE) <= .62f) return foreground(pixels, SIZE)
        }
        return flat(whole(icon), SIZE)
    }

    private fun coverage(pixels: IntArray, size: Int): Float = pixels.count { alpha(it) >= 128 } / (size * size).toFloat()

    /** A layer drawn as it shows on the middle 72dp of its 108dp canvas. */
    private fun layer(drawable: Drawable): IntArray = render { canvas ->
        drawable.setBounds(-EXTRA, -EXTRA, SIZE + EXTRA, SIZE + EXTRA)
        drawable.draw(canvas)
    }

    /** The icon as it is shown, in the phone's own shape. */
    private fun whole(drawable: Drawable): IntArray = render { canvas ->
        drawable.setBounds(0, 0, SIZE, SIZE)
        drawable.draw(canvas)
    }

    private fun render(draw: (Canvas) -> Unit): IntArray {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        draw(Canvas(bitmap))
        val pixels = IntArray(SIZE * SIZE)
        bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        bitmap.recycle()
        return pixels
    }

    /** A monochrome layer's alpha is the sign. */
    fun monochrome(pixels: IntArray, size: Int): FloatArray? =
        clean(FloatArray(size * size) { alpha(pixels[it]) / 255f }, size)

    /** A coloured foreground's alpha is the shape; a clearly different second colour is cut out as a hole. */
    fun foreground(pixels: IntArray, size: Int): FloatArray? {
        val n = size * size
        val labs = FloatArray(n * 3)
        var opaque = 0
        for (p in pixels) {
            if (alpha(p) < 128) continue
            lab(p, labs, opaque * 3)
            opaque++
        }
        val main = mainColour(labs, opaque) ?: return null
        var second = 0
        for (i in 0 until opaque) if (distance(labs, i * 3, main) > SECOND) second++
        val cut = second.toFloat() / opaque in .06f..0.45f
        val mask = FloatArray(n)
        val one = FloatArray(3)
        for (i in 0 until n) {
            val p = pixels[i]
            val a = alpha(p)
            if (a == 0) continue
            var shape = a / 255f
            if (cut) {
                lab(p, one, 0)
                shape *= 1f - soft(distance(one, 0, main), LOW, HIGH)
            }
            mask[i] = shape
        }
        return clean(mask, size)
    }

    /** A flat icon's mark is what differs from its ring's background, inside the icon's own rounded shape. */
    fun flat(pixels: IntArray, size: Int): FloatArray? {
        val n = size * size
        val ring = ring(pixels, size) ?: return null
        val labs = ring.first
        val count = ring.second
        val bg = mainColour(labs, count) ?: return null
        var agree = 0
        for (i in 0 until count) if (distance(labs, i * 3, bg) <= .08f) agree++
        if (agree < count * .6f) return null
        val mask = FloatArray(n)
        val one = FloatArray(3)
        for (i in 0 until n) {
            val p = pixels[i]
            val a = alpha(p)
            if (a == 0) continue
            lab(p, one, 0)
            mask[i] = soft(distance(one, 0, bg), LOW, HIGH) * (a / 255f)
        }
        return clean(mask, size)
    }

    private fun ring(pixels: IntArray, size: Int): Pair<FloatArray, Int>? {
        val inset = (size * .14f).roundToInt().coerceAtLeast(1)
        val lo = inset
        val hi = size - 1 - inset
        if (hi < lo) return null
        val labs = FloatArray((4 * size + 4) * 3)
        var count = 0
        for (y in lo..hi) for (x in lo..hi) {
            if (x != lo && x != hi && y != lo && y != hi) continue
            val p = pixels[y * size + x]
            if (alpha(p) < 128) continue
            lab(p, labs, count * 3)
            count++
        }
        return if (count == 0) null else labs to count
    }

    /** Keeps only a clean shape: 3 to 65 percent covered, at most 14 parts, longer side at least 30 percent. */
    fun clean(mask: FloatArray, size: Int): FloatArray? {
        val n = size * size
        val on = BooleanArray(n) { mask[it] >= .5f }
        val seen = BooleanArray(n)
        val stack = IntArray(n)
        var parts = 0
        var kept = 0
        var minX = size
        var maxX = -1
        var minY = size
        var maxY = -1
        for (start in 0 until n) {
            if (!on[start] || seen[start]) continue
            val cells = ArrayList<Int>()
            var top = 0
            stack[top++] = start
            seen[start] = true
            while (top > 0) {
                val p = stack[--top]
                cells.add(p)
                val x = p % size
                val y = p / size
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until size || ny !in 0 until size) continue
                    val q = ny * size + nx
                    if (on[q] && !seen[q]) {
                        seen[q] = true
                        stack[top++] = q
                    }
                }
            }
            if (cells.size < 6) {
                for (p in cells) mask[p] = 0f
            } else {
                parts++
                kept += cells.size
                for (p in cells) {
                    val x = p % size
                    val y = p / size
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (parts == 0 || parts > 14) return null
        val cover = kept.toFloat() / n
        if (cover < .03f || cover > .65f) return null
        if (maxOf(maxX - minX + 1, maxY - minY + 1) < .30f * size) return null
        return mask
    }

    /** Trims [mask] to its bounds and centres it, longer side filling [out], as white ARGB with alpha as the shape. */
    fun frame(mask: FloatArray, size: Int, out: Int): IntArray {
        if (out <= 0) return IntArray(0)
        val result = IntArray(out * out)
        var left = size
        var right = -1
        var top = size
        var bottom = -1
        for (y in 0 until size) for (x in 0 until size) {
            if (mask[y * size + x] >= .5f) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        if (right < left || bottom < top) return result
        val w = right - left + 1
        val h = bottom - top + 1
        val scale = out / maxOf(w, h).toFloat()
        val offsetX = (out - w * scale) / 2f
        val offsetY = (out - h * scale) / 2f
        for (y in 0 until out) for (x in 0 until out) {
            val sx = left - .5f + (x + .5f - offsetX) / scale
            val sy = top - .5f + (y + .5f - offsetY) / scale
            val a = (sample(mask, size, sx, sy) * 255f + .5f).toInt().coerceIn(0, 255)
            result[y * out + x] = (a shl 24) or 0x00FFFFFF
        }
        return result
    }

    private fun sample(mask: FloatArray, size: Int, x: Float, y: Float): Float {
        if (x < -1f || y < -1f || x > size || y > size) return 0f
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        fun at(ix: Int, iy: Int): Float = if (ix in 0 until size && iy in 0 until size) mask[iy * size + ix] else 0f
        val top = at(x0, y0) * (1f - fx) + at(x0 + 1, y0) * fx
        val bottom = at(x0, y0 + 1) * (1f - fx) + at(x0 + 1, y0 + 1) * fx
        return top * (1f - fy) + bottom * fy
    }

    private fun soft(value: Float, low: Float, high: Float): Float {
        val t = ((value - low) / (high - low)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun alpha(p: Int): Int = p ushr 24

    private fun mainColour(labs: FloatArray, count: Int): FloatArray? {
        if (count == 0) return null
        val bins = IntArray(BINS * BINS * BINS)
        for (i in 0 until count) {
            val at = i * 3
            bins[bin(labs[at], labs[at + 1], labs[at + 2])]++
        }
        var best = 0
        for (i in bins.indices) if (bins[i] > bins[best]) best = i
        var l = 0f
        var a = 0f
        var b = 0f
        var n = 0
        for (i in 0 until count) {
            val at = i * 3
            if (bin(labs[at], labs[at + 1], labs[at + 2]) == best) {
                l += labs[at]
                a += labs[at + 1]
                b += labs[at + 2]
                n++
            }
        }
        return floatArrayOf(l / n, a / n, b / n)
    }

    private fun bin(l: Float, a: Float, b: Float): Int {
        val i = (l / BIN).toInt().coerceIn(0, BINS - 1)
        val j = ((a + .5f) / BIN).toInt().coerceIn(0, BINS - 1)
        val k = ((b + .5f) / BIN).toInt().coerceIn(0, BINS - 1)
        return (i * BINS + j) * BINS + k
    }

    private fun distance(labs: FloatArray, at: Int, to: FloatArray): Float {
        val dl = labs[at] - to[0]
        val da = labs[at + 1] - to[1]
        val db = labs[at + 2] - to[2]
        return sqrt(dl * dl + da * da + db * db)
    }

    private fun lab(p: Int, out: FloatArray, at: Int) {
        val r = linear(p shr 16 and 0xff)
        val g = linear(p shr 8 and 0xff)
        val b = linear(p and 0xff)
        val l = cbrt(.4122215f * r + .5363325f * g + .0514460f * b)
        val m = cbrt(.2119035f * r + .6806995f * g + .1073970f * b)
        val s = cbrt(.0883025f * r + .2817188f * g + .6299787f * b)
        out[at] = .2104542553f * l + .7936177850f * m - .0040720468f * s
        out[at + 1] = 1.9779984951f * l - 2.4285922050f * m + .4505937099f * s
        out[at + 2] = .0259040371f * l + .7827717662f * m - .8086757660f * s
    }

    private fun linear(c: Int): Float = (c / 255f).let {
        if (it <= .04045f) it / 12.92f else Math.pow(((it + .055f) / 1.055f).toDouble(), 2.4).toFloat()
    }
}
