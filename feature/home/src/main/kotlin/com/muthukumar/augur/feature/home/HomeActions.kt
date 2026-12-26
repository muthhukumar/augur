package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.content.Intent

/** Where home leads inside Augur. */
enum class Door { SETTINGS, LEARNED, WALLPAPER, PLACES, LOG }

/** What home needs its activity for. */
interface HomeActions {
    /** Asks Android for the widget, lets it set itself up, and adds it. */
    fun addWidget(info: AppWidgetProviderInfo)
    fun setUpWidget(id: Int)
    fun fix(missing: Missing)
    fun askForContacts()
    /** Contacts, the call log and calling: what the people he calls need. */
    fun askForPeople()
    fun showNotifications()
    fun open(door: Door)
    /** False when nothing on the phone handles it. */
    fun start(intent: Intent): Boolean
    /** The empty band of the screen, for the wallpaper to draw in. */
    fun wallpaperSpace(top: Int, bottom: Int)
}
