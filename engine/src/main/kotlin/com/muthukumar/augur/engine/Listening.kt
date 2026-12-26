package com.muthukumar.augur.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/** Music played from [from] to [until]. */
data class Listen(val pkg: String, val from: Long, val until: Long, val placeId: Long?)

/**
 * The music you usually play at this time and place: on [days] of the last [of] days like today you
 * used the phone here about now. Days like today are weekdays, or weekend days when [weekend].
 */
data class Usual(val pkg: String, val days: Int, val of: Int, val weekend: Boolean, val named: Boolean)

/**
 * Whether it is about the time you play music. It counts days instead of learning weights, so home can
 * say why it offers it. The limits are from the owner's five weeks: they would have offered music on
 * five days, and it was opened within the next hour and a half on three of them.
 */
object Listening {
    /** How far back it looks. */
    const val SPAN_DAYS = 28
    const val SPAN_MS = (SPAN_DAYS + 1) * 24L * 60 * 60 * 1000
    /** "About now". */
    private const val NEAR_MS = 60 * 60 * 1000L
    /** After listening it isn't offered again for this long: you just did. */
    private const val REST_MS = 2 * 60 * 60 * 1000L
    private const val MIN_DAYS = 3
    private const val MIN_SHARE = 1 / 3.0

    /**
     * What you usually play about [now] at [placeId], from [listens] and from the launches of [players]
     * in [log]: opening a music app stands for listening in the time before Augur noted what played.
     */
    fun usual(listens: List<Listen>, players: Set<String>, log: UsageLog, now: Long, placeId: Long?, zone: ZoneId): Usual? {
        val heard = listens + log.opens(players, now - SPAN_MS)
        if (heard.any { it.until > now - REST_MS }) return null
        val today = Instant.ofEpochMilli(now).atZone(zone)
        val weekend = today.dayOfWeek >= DayOfWeek.SATURDAY
        val byApp = HashMap<String, Int>()
        var days = 0
        var of = 0
        for (back in 1L..SPAN_DAYS) {
            val then = today.minusDays(back)
            if (then.dayOfWeek >= DayOfWeek.SATURDAY != weekend) continue
            val from = then.toInstant().toEpochMilli() - NEAR_MS
            val until = from + 2 * NEAR_MS
            val apps = heard.filter { it.placeId == placeId && it.from <= until && it.until >= from }.mapTo(HashSet()) { it.pkg }
            if (apps.isNotEmpty()) days++
            if (apps.isNotEmpty() || log.usedAt(placeId, from, until)) of++
            for (app in apps) byApp.merge(app, 1, Int::plus)
        }
        if (days < MIN_DAYS || days < of * MIN_SHARE) return null
        return Usual(byApp.maxBy { it.value }.key, days, of, weekend, named = placeId != null)
    }
}
