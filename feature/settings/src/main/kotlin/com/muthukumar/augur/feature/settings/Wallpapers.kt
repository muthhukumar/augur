package com.muthukumar.augur.feature.settings

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import com.muthukumar.augur.core.context.Learned
import com.muthukumar.augur.core.design.HomeLegibility
import com.muthukumar.augur.core.design.HomeTextChoice
import com.muthukumar.augur.core.design.HomeTone
import com.muthukumar.augur.engine.RhythmStyle
import com.muthukumar.augur.engine.RhythmWeek
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.sqrt

/** What is behind home: its [colors] (ARGB, most of the picture first; empty when Android doesn't share them) and how home reads over it. */
data class WallpaperNow(val name: String, val rhythm: Boolean, val colors: List<Int>, val tone: HomeTone, val why: String)

data class WallpaperChoices(val text: HomeTextChoice = HomeTextChoice.AUTO, val style: RhythmStyle = RhythmStyle.RING, val rise: Boolean = false)

enum class WallpaperTarget(val label: String, val words: String, val flags: Int) {
    HOME("Home", "home", WallpaperManager.FLAG_SYSTEM),
    LOCK("Lock", "the lock screen", WallpaperManager.FLAG_LOCK),
    BOTH("Both", "home and the lock screen", WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK),
}

/** A photo on its way to being the wallpaper. */
sealed interface Photo {
    data object Opening : Photo
    data object Unreadable : Photo
    /** Being placed; [setting] while Android takes it, [refused] when it didn't. */
    data class Placing(val image: Bitmap, val setting: Setting? = null, val refused: Boolean = false) : Photo
}

/** The part of the photo being set, [width] × [height] in its own pixels. */
data class Setting(val target: WallpaperTarget, val width: Int, val height: Int)

/** Why home's text is light or dark. [supportsDark] is null when the wallpaper's colours aren't known. */
internal fun toneWords(choice: HomeTextChoice, supportsDark: Boolean?, tone: HomeTone): String {
    val text = if (tone.lightText) "light" else "dark"
    val why = when {
        choice != HomeTextChoice.AUTO -> "You chose $text text."
        supportsDark == null -> "Android didn't share this wallpaper's colours, so home follows the system theme: $text text."
        supportsDark -> "This wallpaper is light, so home uses dark text."
        else -> "This wallpaper is dark, so home uses light text."
    }
    return "$why The shade behind the bottom of home is ${(tone.scrimAlpha * 100).toInt()}% strong."
}

/** Your week as the rhythm wallpaper draws it. */
internal fun Learned.rhythm(): RhythmWeek {
    val most = sqrt(week.maxOf { it.opens }.coerceAtLeast(1).toFloat())
    return RhythmWeek(FloatArray(RhythmWeek.HOURS) { sqrt(week[it].opens.toFloat()) / most }, week.sumOf { it.opens })
}

/** Reading and changing the phone's wallpaper. */
class Wallpapers @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager get() = WallpaperManager.getInstance(context)

    /** The rhythm wallpaper's service lives in the app module. */
    val rhythm: ComponentName get() = ComponentName(context.packageName, "com.muthukumar.augur.RhythmWallpaperService")

    suspend fun now(choice: HomeTextChoice): WallpaperNow = withContext(Dispatchers.IO) {
        val live = runCatching { manager.wallpaperInfo }.getOrNull()
        val rhythmSet = live?.component == rhythm
        val name = when {
            rhythmSet -> "Your week"
            live != null -> runCatching { live.loadLabel(context.packageManager).toString() }.getOrDefault("A live wallpaper")
            else -> "A picture"
        }
        val colors = runCatching { manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
        val supportsDark = colors?.let { it.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0 }
        val systemDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val tone = HomeLegibility.of(choice, supportsDark, colors?.primaryColor?.toArgb()?.let(HomeLegibility::luminance), systemDark)
        WallpaperNow(name, rhythmSet, listOfNotNull(colors?.primaryColor, colors?.secondaryColor).map { it.toArgb() }, tone, toneWords(choice, supportsDark, tone))
    }

    /** The photo at [uri], big enough to zoom into; null when it can't be read. */
    suspend fun open(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val longest = context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) } * 2
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(CropMath.sampleSize(info.size.width, info.size.height, longest))
            }
        }.onFailure { Log.w(TAG, "can't open the photo", it) }.getOrNull()
    }

    /** False when Android refused it. */
    suspend fun set(image: Bitmap, crop: CropRect, target: WallpaperTarget): Boolean = withContext(Dispatchers.IO) {
        runCatching { manager.setBitmap(image, Rect(crop.left, crop.top, crop.right, crop.bottom), true, target.flags) != 0 }
            .onFailure { Log.w(TAG, "can't set the wallpaper", it) }.getOrDefault(false)
    }

    private companion object { const val TAG = "AugurWallpaper" }
}
