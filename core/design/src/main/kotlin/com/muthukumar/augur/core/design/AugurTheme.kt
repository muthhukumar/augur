package com.muthukumar.augur.core.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import dev.tint.TintConfig
import dev.tint.TintTheme

/** Augur's look is Tint's. Pages follow the system's light or dark. */
@Composable
fun AugurTheme(content: @Composable () -> Unit) = TintTheme(TintConfig(dark = isSystemInDarkTheme()), content)

/** What sits on the wallpaper is light or dark to suit the wallpaper, not the system. */
@Composable
fun HomeTheme(tone: HomeTone, content: @Composable () -> Unit) = TintTheme(TintConfig(dark = tone.lightText), content)
