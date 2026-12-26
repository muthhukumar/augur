package com.muthukumar.augur.core.context

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Bundle

/** Only debug builds run in the simulator. */
@Suppress("UNUSED_PARAMETER")
internal object Simulator {
    fun apps(context: Context): List<AppEntry> = emptyList()
    fun icon(context: Context, app: AppEntry): Drawable? = null
    fun start(context: Context, app: AppEntry): Boolean = false
    fun notes(context: Context): Map<String, Note> = emptyMap()
    fun music(context: Context): Music? = null
    fun installing(context: Context): List<Installing> = emptyList()
    fun friends(context: Context): List<Friend> = emptyList()
    fun calls(context: Context): List<RawCall> = emptyList()
    fun quiet(context: Context): Boolean = false
    fun alarm(context: Context): Long? = null
    fun door(context: Context, authority: String, method: String, arg: String?, extras: Bundle?): Bundle? = null
}

@Suppress("UNUSED_PARAMETER")
fun simulatorWallpaper(context: Context): Drawable? = null
