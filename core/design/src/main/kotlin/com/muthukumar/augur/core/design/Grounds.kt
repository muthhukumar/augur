package com.muthukumar.augur.core.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.tint.Tint
import dev.tint.TintConfig
import dev.tint.TintTheme
import dev.tint.oklch

/** What something on home stands on, and the colours of what is on it. Always solid, so it reads over any wallpaper. */
@Immutable
data class Ground(val color: Color, val ink: Color, val ink2: Color, val isPaper: Boolean = false)

/**
 * The grounds of home's cards. An app's hue colours its own; a black, white or grey app gets paper. They
 * are the same over a light and a dark wallpaper, so what is on them is drawn inside [OnGround].
 */
object Grounds {
    private const val WARM = 95f

    /** What a black, white or grey app stands for on a card of its own. */
    @Composable fun quiet(): Ground = Tint.colors.let { Ground(it.surface3, it.ink, it.ink2) }

    /** A card, where words have to be read. */
    fun deep(hue: Float): Ground = Ground(oklch(.39f, .115f, hue), oklch(.97f, .025f, hue), oklch(.87f, .06f, hue))

    val paper = Ground(oklch(.94f, .006f, WARM), oklch(.2f, .006f, WARM), oklch(.42f, .006f, WARM), isPaper = true)

    /** More than he wanted. */
    val over = Ground(oklch(.55f, .2f, 18f), oklch(.99f, .01f, 18f), oklch(.94f, .05f, 18f))

    /** Something didn't work, or needs him. */
    val wrong = Ground(oklch(.42f, .13f, 25f), oklch(.97f, .025f, 25f), oklch(.88f, .06f, 25f))
}

/** Tint's own parts in the colours that suit [ground]. */
@Composable
fun OnGround(ground: Ground? = null, content: @Composable () -> Unit) = TintTheme(TintConfig(dark = ground?.isPaper != true), content)
