package com.muthukumar.augur.core.context

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import androidx.core.graphics.createBitmap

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

    /** Another app's own icon can't be read there: a coloured tile with its first letters stands in. */
    fun icon(app: AppEntry): Drawable? {
        if (!running) return null
        val size = 192
        val hue = (app.pkg.hashCode() and 0xffff) % 360f
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.62f)) }
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), 44f, 44f, paint)
        paint.apply { color = Color.WHITE; textSize = 84f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        canvas.drawText(app.label.take(2), size / 2f, size / 2f + 30f, paint)
        return BitmapDrawable(null, bitmap)
    }

    fun start(context: Context, app: AppEntry): Boolean {
        if (running) context.startActivity(Intent(Intent.ACTION_MAIN).setComponent(app.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return running
    }
}
