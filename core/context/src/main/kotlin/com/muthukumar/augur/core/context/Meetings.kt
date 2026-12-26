package com.muthukumar.augur.core.context

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract.Instances
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** An event going on or coming up in the next 12 hours. Its title is for showing, never for storing. */
data class Meeting(val eventId: Long, val title: String, val start: Long, val end: Long)

/** When the event going on ends, and when the next one starts. */
data class MeetingTimes(val busyUntil: Long?, val nextStart: Long?)

/** The calendar, read only with permission. */
@Singleton
class Meetings @Inject constructor(@ApplicationContext private val context: Context) {

    /** Events of the next 12 hours, in order. All-day ones and time marked as free don't count. */
    fun upcoming(now: Long): List<Meeting> {
        if (!context.granted(Manifest.permission.READ_CALENDAR)) return emptyList()
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, now); ContentUris.appendId(it, now + LOOKAHEAD_MS) }.build()
        val columns = arrayOf(Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END)
        val where = "${Instances.ALL_DAY} = 0 AND ${Instances.AVAILABILITY} != ${Instances.AVAILABILITY_FREE} AND ${Instances.END} > ?"
        return buildList {
            context.contentResolver.query(uri, columns, where, arrayOf(now.toString()), "${Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) add(Meeting(c.getLong(0), c.getString(1) ?: "Event", c.getLong(2), c.getLong(3)))
            }
        }
    }

    /** The meeting times around [now], for the log. */
    fun around(now: Long): MeetingTimes = runCatching { upcoming(now) }.getOrDefault(emptyList()).let { all ->
        MeetingTimes(busyUntil = all.filter { it.start <= now }.maxOfOrNull { it.end }, nextStart = all.firstOrNull { it.start > now }?.start)
    }

    private companion object { const val LOOKAHEAD_MS = 12 * 60 * 60 * 1000L }
}
