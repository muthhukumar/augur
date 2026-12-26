package com.muthukumar.augur.feature.home

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserManager
import android.util.SizeF
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** What home does with a touch on a widget. Movement is in screen pixels since the finger went down. */
interface WidgetGestures {
    fun onTap()
    /** Held still. */
    fun onHold()
    /** Held, then moved: the widget comes along. */
    fun onCarry(dx: Float, dy: Float)
    /** The finger that carried it let go. */
    fun onDrop()
    /** Swiped sideways (stacks only). */
    fun onSwipe(dx: Float)
    fun onSwipeEnd(velocityX: Float)
}

/**
 * A hosted widget that keeps its own taps and scrolls, and gives home the rest: a hold, a hold that
 * moves, and in a stack ([swipes]) a sideways swipe. It measures on the screen, because the view
 * itself moves with the finger.
 */
class HomeWidgetView(context: Context) : AppWidgetHostView(context) {
    var gestures: WidgetGestures? = null
    var swipes = false

    private enum class Touch { DOWN, SCROLLING, SWIPING, HELD, CARRIED }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val holdMs = ViewConfiguration.getLongPressTimeout().toLong()
    private var touch = Touch.DOWN
    private var downX = 0f
    private var downY = 0f
    private var velocity: VelocityTracker? = null
    private val hold = Runnable {
        touch = Touch.HELD
        parent?.requestDisallowInterceptTouchEvent(true)
        // The next event is intercepted, which sends the widget's own views ACTION_CANCEL.
        gestures?.onHold()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = follow(ev)

    /** Claims every touch, on the blank parts of a widget too, where only this view is hit. */
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        follow(ev)
        super.onTouchEvent(ev)
        return true
    }

    /** Sees every event of a gesture once: before the widget's views do, or after home took it over. True when it is home's. */
    private fun follow(ev: MotionEvent): Boolean {
        var ours = false
        val dx = ev.rawX - downX
        val dy = ev.rawY - downY
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (touch == Touch.DOWN && velocity != null && ev.eventTime == ev.downTime && downX == ev.rawX && downY == ev.rawY) return false
                touch = Touch.DOWN
                downX = ev.rawX
                downY = ev.rawY
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
                removeCallbacks(hold)
                postDelayed(hold, holdMs)
            }
            MotionEvent.ACTION_MOVE -> {
                val moved = abs(dx) > slop || abs(dy) > slop
                if (moved && touch == Touch.DOWN) {
                    removeCallbacks(hold)
                    touch = if (swipes && abs(dx) > abs(dy) * 1.2f) Touch.SWIPING else Touch.SCROLLING
                    if (touch == Touch.SWIPING) parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (moved && touch == Touch.HELD) touch = Touch.CARRIED
                if (touch == Touch.CARRIED) gestures?.onCarry(dx, dy)
                if (touch == Touch.SWIPING) gestures?.onSwipe(dx)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                ours = touch != Touch.DOWN && touch != Touch.SCROLLING
                when (touch) {
                    Touch.DOWN -> if (ev.actionMasked == MotionEvent.ACTION_UP && velocity != null) gestures?.onTap()
                    Touch.SWIPING -> { velocity?.computeCurrentVelocity(1000); gestures?.onSwipeEnd(velocity?.xVelocity ?: 0f) }
                    Touch.CARRIED -> gestures?.onDrop()
                    else -> Unit
                }
                touch = Touch.SCROLLING
                velocity?.recycle()
                velocity = null
            }
        }
        velocity?.let { v ->
            val onScreen = MotionEvent.obtain(ev)
            onScreen.setLocation(ev.rawX, ev.rawY)
            v.addMovement(onScreen)
            onScreen.recycle()
        }
        return ours || touch != Touch.DOWN && touch != Touch.SCROLLING
    }

    /** Tells the widget its real size on the grid, in dp. */
    fun fitTo(widthDp: Float, heightDp: Float) = updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp)))
}

/** Augur's single `AppWidgetHost`. Listening follows `HomeActivity` start/stop. */
@Singleton
class WidgetHost @Inject constructor(@ApplicationContext private val context: Context) {
    private val host = object : AppWidgetHost(context, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView = HomeWidgetView(context)
    }
    private val manager = AppWidgetManager.getInstance(context)

    fun startListening() = runCatching { host.startListening() }
    fun stopListening() = runCatching { host.stopListening() }

    fun allocate(): Int = host.allocateAppWidgetId()
    fun delete(id: Int) = host.deleteAppWidgetId(id)
    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    /** True when Android bound it without asking; otherwise ask with [bindIntent]. */
    fun bindIfAllowed(id: Int, info: AppWidgetProviderInfo): Boolean = manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)

    fun bindIntent(id: Int, info: AppWidgetProviderInfo): Intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)

    fun createView(activityContext: Context, id: Int, info: AppWidgetProviderInfo): HomeWidgetView =
        host.createView(activityContext, id, info) as HomeWidgetView

    /** Opens the widget's own set-up screen; it answers in `onActivityResult`. */
    fun configure(activity: Activity, id: Int, requestCode: Int) = host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null)

    /** Every provider across the user's profiles. */
    fun providers(): List<AppWidgetProviderInfo> =
        context.getSystemService(UserManager::class.java).userProfiles.flatMap { manager.getInstalledProvidersForProfile(it) }

    private companion object { const val HOST_ID = 1024 }
}
