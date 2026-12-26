package com.muthukumar.augur.core.context

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale

/**
 * apksim (`make sim`) has other apps on the device but no `LauncherApps` for them, so a debug build
 * reads and starts them through the package manager. Release builds don't have this.
 */
internal object Simulator {
    private val running = java.io.File("/system/bin/apksim").exists() || System.getProperty("java.vm.name") != "Dalvik"

    fun apps(context: Context): List<AppEntry> {
        if (!running) return emptyList()
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { r ->
            AppEntry(r.activityInfo.packageName, r.loadLabel(pm).toString(), r.activityInfo.let { android.content.ComponentName(it.packageName, it.name) }, Process.myUserHandle(), 0L)
        }
    }

    /**
     * Another app's own icon can't be read there. `tools/sim.py` puts the real ones in `files/sim-icons`,
     * cut here to the shape a phone gives them; without one, a coloured tile with the app's first letters.
     */
    fun icon(context: Context, app: AppEntry): Drawable? {
        if (!running) return null
        val size = 192
        BitmapFactory.decodeFile("${context.filesDir}/sim-icons/${app.pkg}.png")?.let { real ->
            val bitmap = createBitmap(size, size)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val shape = RectF(0f, 0f, size.toFloat(), size.toFloat())
            val canvas = Canvas(bitmap)
            canvas.drawRoundRect(shape, size * .28f, size * .28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }) // some pictures have no ground
            paint.shader = BitmapShader(real.scale(size, size), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(shape, size * .28f, size * .28f, paint)
            return BitmapDrawable(null, bitmap)
        }
        val hue = (app.pkg.hashCode() and 0xffff) % 360f
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.62f)) }
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), 44f, 44f, paint)
        paint.apply { color = Color.WHITE; textSize = 84f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        canvas.drawText(app.label.take(2), size / 2f, size / 2f + 30f, paint)
        return BitmapDrawable(null, bitmap)
    }

    /** The simulator has no other apps' notifications or installs: `tools/sim.py --samples` puts some of both on home, and music. */
    private fun samples(context: Context) = running && context.filesDir.resolve("sim-samples").exists()

    fun notes(context: Context): Map<String, Note> {
        if (!samples(context)) return emptyMap()
        val now = System.currentTimeMillis()
        return listOf(
            Note("a", "com.whatsapp", "Amma", "Did you eat?", now - 3 * 60_000, person = true, sinceTs = now - 8 * 60_000),
            Note("b", "com.whatsapp", "Karthik", "Court is booked for 7", now - 25 * 60_000, person = true, sinceTs = now - 25 * 60_000),
            Note("c", "com.microsoft.teams", "Standup notes", "Three things from today", now - 2 * 3_600_000),
        ).associateBy { it.key }
    }

    fun music(context: Context): Music? {
        if (!samples(context)) return null
        val now = System.currentTimeMillis()
        val playback = Playback(
            "com.google.android.apps.youtube.music", playing = true, "Vaa Vaathi", "G. V. Prakash Kumar", cover(), 233_000,
            Position(97_000, SystemClock.elapsedRealtime(), 1f), hasPrevious = true, hasNext = true, seeks = true,
        )
        return Music(playback, now - 97_000, null)
    }

    /** A record sleeve to look at: a low sun. */
    private fun cover(): Bitmap {
        val size = 300f
        val bitmap = createBitmap(300, 300)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, size, 0xFF28346B.toInt(), 0xFFE8743B.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size, size, paint)
        paint.shader = null
        paint.color = 0xFFFFD9A0.toInt()
        canvas.drawCircle(size * .5f, size * .62f, size * .2f, paint)
        paint.color = 0xFF1C2246.toInt()
        canvas.drawRect(0f, size * .7f, size, size, paint)
        return bitmap
    }

    fun installing(context: Context): List<Installing> =
        if (samples(context)) listOf(Installing(1, "Signal", null, 0.62f, 71_000_000L)) else emptyList()

    fun start(context: Context, app: AppEntry): Boolean {
        if (running) context.startActivity(Intent(Intent.ACTION_MAIN).setComponent(app.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return running
    }
}
