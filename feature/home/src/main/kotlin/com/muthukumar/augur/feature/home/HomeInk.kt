package com.muthukumar.augur.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.tint.Tint

/** What stands on the wallpaper: a Tint surface that lets a little of it through. */
@Composable
internal fun Modifier.onWallpaper(shape: Shape, color: Color = Tint.colors.surface): Modifier =
    clip(shape).background(color.copy(alpha = .9f)).border(1.dp, Tint.colors.line, shape)

/** Text straight on the wallpaper: light text has a soft shadow, so it reads over a bright spot too. */
@Composable
internal fun TextStyle.onWallpaper(): TextStyle = if (!Tint.colors.isDark) this else with(LocalDensity.current) {
    copy(shadow = Shadow(Color.Black.copy(alpha = .55f), Offset(0f, 1.dp.toPx()), 3.dp.toPx()))
}
