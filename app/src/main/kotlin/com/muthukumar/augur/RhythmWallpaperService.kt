package com.muthukumar.augur

import android.app.WallpaperColors
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceHolder
import com.muthukumar.augur.core.context.AppScope
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.RhythmGeometry
import com.muthukumar.augur.engine.RhythmStyle
import com.muthukumar.augur.engine.RhythmWeek
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import javax.inject.Inject

/**
 * The rhythm wallpaper: your week of launches as a quiet ring, with the current hour marked.
 *
 * It has no animation loop. It draws when it becomes visible, when its surface or the theme changes,
 * and on the hour while visible; when hidden it holds no timer and does no work. The optional "rise"
 * plays for [RISE_MS] on each show and stops early if any frame takes longer than [FRAME_BUDGET_MS].
 */
@AndroidEntryPoint
class RhythmWallpaperService : WallpaperService() {
    @Inject lateinit var db: AugurDatabase
    @Inject lateinit var settings: SettingsStore
    @Inject @AppScope lateinit var scope: CoroutineScope

    private val engines = mutableSetOf<RhythmEngine>()

    override fun onCreateEngine(): Engine = RhythmEngine().also { engines += it }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        engines.forEach { it.onThemeChanged() }
    }

    /** What one frame shows. Rebuilt off the main thread, swapped in whole. */
    private data class Scene(
        val week: RhythmWeek,
        val builtTs: Long,
        val style: RhythmStyle,
        val rise: Boolean,
    )

    inner class RhythmEngine : Engine() {
        private val main = Handler(Looper.getMainLooper())
        private var scene = Scene(RhythmWeek.EMPTY, 0L, RhythmStyle.RING, false)
        private var visible = false
        private var width = 0
        private var height = 0
        private var load: Job? = null
        private var settingsJob: Job? = null
        private var riseStart = 0L
        private var dark = isDark()
        /** The free band above home's zones, sent by home ([FREE_SPACE]); null until it does. */
        private var freeTop: Float? = null
        private var freeBottom: Float? = null
        private val tick = Runnable { onHour() }

        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            // Style or rise changed in Settings: reload, drawn on the next show (or now if visible).
            settingsJob = scope.launch {
                settings.data.map { it.wallpaper.rhythmStyle to it.wallpaper.rhythmRise }.distinctUntilChanged().collect { refresh(force = true) }
            }
        }

        override fun onDestroy() {
            main.removeCallbacks(tick)
            load?.cancel()
            settingsJob?.cancel()
            engines -= this
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            super.onSurfaceChanged(holder, format, w, h)
            width = w
            height = h
            draw(1f)
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            draw(1f)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            main.removeCallbacks(tick)
            if (!visible) return
            if (scene.rise && !isPreview) startRise() else draw(1f)
            scheduleHour()
            refresh(force = false)
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            if (action == FREE_SPACE && y >= x) {
                if (freeTop != x.toFloat() || freeBottom != y.toFloat()) {
                    freeTop = x.toFloat()
                    freeBottom = y.toFloat()
                    Log.i(TAG, "free band $x..$y")
                    if (visible) draw(1f)
                }
            }
            return null
        }

        override fun onComputeColors(): WallpaperColors {
            val hints = if (dark) WallpaperColors.HINT_SUPPORTS_DARK_THEME else WallpaperColors.HINT_SUPPORTS_DARK_TEXT
            return WallpaperColors(Color.valueOf(paper), Color.valueOf(paper), Color.valueOf(paper), hints)
        }

        fun onThemeChanged() {
            val now = isDark()
            if (now == dark) return
            dark = now
            notifyColorsChanged()
            if (visible) draw(1f)
        }

        private fun onHour() {
            if (!visible) return
            draw(1f)
            scheduleHour()
            refresh(force = true)
        }

        private fun scheduleHour() {
            main.removeCallbacks(tick)
            main.postDelayed(tick, RhythmGeometry.untilNextHour(System.currentTimeMillis(), ZoneId.systemDefault()) + 250)
        }

        /** Re-reads launches (at most hourly unless [force]); redraws if anything changed. */
        private fun refresh(force: Boolean) {
            if (load?.isActive == true) { if (force) load?.cancel() else return }
            load = scope.launch {
                val next = runCatching { build(force) }.onFailure { Log.w(TAG, "rhythm data unavailable", it) }.getOrNull() ?: return@launch
                if (next == scene) return@launch
                withContext(Dispatchers.Main) {
                    scene = next
                    if (visible) draw(1f)
                }
            }
        }

        private suspend fun build(force: Boolean): Scene = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val s = settings.data.first().wallpaper
            val style = RhythmStyle.entries.getOrElse(s.rhythmStyle) { RhythmStyle.RING }
            val stale = force || now - scene.builtTs > STALE_MS
            val week = if (stale) {
                val launches = db.logDao().launchTimesSince(now - RhythmWeek.WEEKS * RhythmWeek.WEEK_MS)
                RhythmWeek.of(launches, now, ZoneId.systemDefault())
            } else scene.week
            Scene(week, if (stale) now else scene.builtTs, style, s.rhythmRise)
        }

        // -------------------------------------------------------------- rise (opt-in)

        private val frame = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!visible) return
                val p = ((SystemClock.uptimeMillis() - riseStart) / RISE_MS.toFloat()).coerceIn(0f, 1f)
                val t0 = SystemClock.elapsedRealtimeNanos()
                draw(ease(p))
                val ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000f
                when {
                    p >= 1f -> Unit
                    ms > FRAME_BUDGET_MS -> { Log.i(TAG, "rise frame %.1f ms over budget; static".format(ms)); draw(1f) }
                    else -> Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }

        private fun startRise() {
            riseStart = SystemClock.uptimeMillis()
            Choreographer.getInstance().removeFrameCallback(frame)
            Choreographer.getInstance().postFrameCallback(frame)
        }

        private fun ease(p: Float): Float = 1f - (1f - p) * (1f - p) * (1f - p)

        // -------------------------------------------------------------- drawing

        private fun draw(progress: Float) {
            if (width == 0 || height == 0) return
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                paint(canvas, scene, progress)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }

        /** Tint's page and ink. */
        private val paper get() = if (dark) 0xFF0B0B0C.toInt() else 0xFFF2F2EF.toInt()
        private val inkColor get() = if (dark) 0xFFF4F4F1.toInt() else 0xFF111112.toInt()

        private fun paint(c: Canvas, s: Scene, progress: Float) {
            val w = width.toFloat()
            val h = height.toFloat()
            c.drawColor(paper)

            val now = HourOfWeek.of(System.currentTimeMillis(), ZoneId.systemDefault())
            // No room above home's zones (widgets fill it): only the background.
            val f = RhythmGeometry.frame(w, h, s.style, freeTop, freeBottom) ?: return
            val density = resources.displayMetrics.density
            val tickW = (2f * Math.PI.toFloat() * f.radius / RhythmWeek.HOURS * (s.style.sweepDeg / 360f) * 0.5f).coerceAtLeast(1.5f * density)
            ink.strokeWidth = tickW

            // A hairline inside the ticks, so an empty week still reads as a week.
            ink.color = inkColor
            ink.alpha = 30
            ink.strokeWidth = 1f * density
            val r0 = f.radius - 6f * density
            c.drawArc(f.cx - r0, f.cy - r0, f.cx + r0, f.cy + r0, s.style.startDeg, s.style.sweepDeg, false, ink)
            ink.strokeWidth = tickW

            val minTick = 3f * density
            for (i in 0 until RhythmWeek.HOURS) {
                val v = if (s.week.empty) 0f else s.week.levels[i]
                val len = minTick + v * (f.maxTick - minTick) * progress
                val deg = RhythmGeometry.angleOf(i, s.style)
                val (x0, y0) = RhythmGeometry.point(f.cx, f.cy, f.radius, deg)
                val (x1, y1) = RhythmGeometry.point(f.cx, f.cy, f.radius + len, deg)
                ink.color = inkColor
                ink.alpha = if (i == now) 255 else if (v == 0f) 40 else (80 + 120 * v).toInt()
                c.drawLine(x0, y0, x1, y1, ink)
            }

            // Now: a dot just past the longest tick.
            val nowDeg = RhythmGeometry.angleOf(now, s.style)
            val (dx, dy) = RhythmGeometry.point(f.cx, f.cy, f.radius + f.maxTick + 9f * density, nowDeg)
            fill.color = inkColor
            fill.alpha = 255
            c.drawCircle(dx, dy, 3.5f * density, fill)

            // Day initials inside the ring; today's in full ink.
            label.textSize = minOf(11f * density, f.radius * 0.16f)
            label.color = inkColor
            for (d in 0 until 7) {
                val (lx, ly) = RhythmGeometry.point(f.cx, f.cy, f.radius - minOf(20f * density, f.radius * 0.3f), RhythmGeometry.dayAngle(d, s.style))
                label.alpha = if (d == now / 24) 230 else 90
                c.drawText(DAYS[d], lx, ly + label.textSize * 0.35f, label)
            }

            if (s.week.empty) {
                label.textSize = 12f * density
                label.alpha = 110
                val y = if (s.style == RhythmStyle.RING) f.cy + f.radius + f.maxTick + 36f * density else f.cy + 6f * density
                c.drawText("Your week fills in as you use your phone", f.cx, y, label)
            }
        }
    }

    private fun isDark() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    companion object {
        private const val TAG = "AugurRhythm"
        /** Home → wallpaper: x = top, y = bottom (px) of the free band above home's zones. */
        const val FREE_SPACE = "com.muthukumar.augur.FREE_SPACE"
        private const val STALE_MS = 3_600_000L
        const val RISE_MS = 600L
        const val FRAME_BUDGET_MS = 8f
        private val DAYS = arrayOf("M", "T", "W", "T", "F", "S", "S")
    }
}
