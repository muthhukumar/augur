package com.muthukumar.augur.feature.settings

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.tint.Text
import dev.tint.Tint
import dev.tint.bleed
import dev.tint.pressable

/** The wallpapers that come with Augur, as he picked them. Each fills a phone's whole screen. The names are kept in his settings. */
enum class Picture(val label: String, @param:DrawableRes val res: Int) {
    SATURN_BLACK("Saturn in black", R.drawable.wallpaper_saturn_black),
    SATURN_WHITE("Saturn in white", R.drawable.wallpaper_saturn_white),
    MOON_BLACK("Moon in black", R.drawable.wallpaper_moon_black),
    MOON_WHITE("Moon in white", R.drawable.wallpaper_moon_white),
    CAT_BRIGHT("Cat in bright water", R.drawable.wallpaper_cat_bright),
    CAT_DARK("Cat in dark water", R.drawable.wallpaper_cat_dark),
    HERON("Heron in the rain", R.drawable.wallpaper_heron),
    BLACK_HOLE("Black hole", R.drawable.wallpaper_black_hole),
    MOUNTAINS("Mountains in mist", R.drawable.wallpaper_mountains),
    STREET("Rainy street", R.drawable.wallpaper_street),
    ROCKET("Rocket and fox", R.drawable.wallpaper_rocket),
    OWL("Starry night with an owl", R.drawable.wallpaper_owl),
    WHALE("Whale in star dust", R.drawable.wallpaper_whale),
    GLACIER("Glacier", R.drawable.wallpaper_glacier),
    EMBER("Ember", R.drawable.wallpaper_ember),
    AURORA("Aurora", R.drawable.wallpaper_aurora),
    RIPPLES("Ripples", R.drawable.wallpaper_ripples),
}

private val THUMB_WIDTH = 104.dp
private val THUMB_HEIGHT = 225.dp

/** All of them side by side, as small phones; the one [onHome] has a ring. A tap shows it on the whole screen first. */
@Composable
internal fun PictureRow(onHome: Picture?, small: suspend (Picture, Int) -> Bitmap, onOpen: (Picture) -> Unit) {
    val c = Tint.colors
    val px = with(LocalDensity.current) { THUMB_WIDTH.roundToPx() }
    val shape = RoundedCornerShape(18.dp)
    LazyRow(Modifier.bleed(Tint.spacing.page), contentPadding = PaddingValues(horizontal = Tint.spacing.page), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(Picture.entries, key = { it.name }) { p ->
            val image by produceState<Bitmap?>(null, p, px) { value = small(p, px) }
            Column(Modifier.width(THUMB_WIDTH).pressable { onOpen(p) }.semantics(mergeDescendants = true) { selected = p == onHome }) {
                Box(Modifier.size(THUMB_WIDTH, THUMB_HEIGHT).clip(shape).background(c.surface2).border(if (p == onHome) 2.dp else 1.dp, if (p == onHome) c.ink else c.line2, shape)) {
                    image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Text(p.label, style = Tint.type.label, modifier = Modifier.padding(top = 8.dp, start = 2.dp))
                if (p == onHome) Text("On home now", style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(start = 2.dp))
            }
        }
    }
}
