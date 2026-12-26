package com.muthukumar.augur.core.context

import android.content.Context
import android.graphics.drawable.Drawable

/** Only debug builds run in the simulator. */
@Suppress("UNUSED_PARAMETER")
internal object Simulator {
    fun apps(context: Context): List<AppEntry> = emptyList()
    fun icon(app: AppEntry): Drawable? = null
    fun start(context: Context, app: AppEntry): Boolean = false
}
