package com.muthukumar.augur.core.context

import android.app.AlarmManager
import android.content.Context
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.graphics.drawable.toBitmap
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** What he was busy with before a long stay somewhere: [app], left for [after] at [leftTs]. */
data class Back(val app: AppEntry, val after: AppEntry, val leftTs: Long)

/** The next alarm, late in the evening: home counts down to it. */
data class Sleep(val alarmTs: Long)

/** When the battery runs out ([charging] false) or is full. Only what Android itself estimates. */
data class Power(val percent: Int, val charging: Boolean, val untilTs: Long)

/** The hour he usually pays: [scan] is the payment app's own way to its scanner, when it offers one. */
data class Pay(val app: AppEntry, val scan: ShortcutEntry?)

/** Someone whose message waits. [sinceTs] is their first one he hasn't seen. */
data class Waiter(val key: String, val name: String, val sinceTs: Long, val note: Note)

/**
 * The few true things home says that only Augur knows: what he left, the alarm, the battery, the payment
 * hour, the apps he just left, and whose messages wait. Reads only while collected; nothing is stored.
 */
@Singleton
class Moments @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AppCatalog,
    private val log: dagger.Lazy<LogDao>,
    private val excluded: ExcludedPackages,
    private val store: NotificationStore,
    private val zone: ZoneId,
) {
    /** The app left for a long stay, if that stay ended less than 30 minutes ago and another app came before it. */
    fun back(now: Flow<Long>): Flow<Back?> =
        stays(now).map { (t, apps, stays) ->
            val pair = backBefore(t, stays) ?: return@map null
            val app = apps.firstOrNull { it.pkg == pair.app.pkg } ?: return@map null
            val after = apps.firstOrNull { it.pkg == pair.after.pkg } ?: return@map null
            Back(app, after, pair.app.to)
        }

    /** From 22:00 to 04:00, the next alarm when it rings within 14 hours. */
    fun sleep(now: Flow<Long>): Flow<Sleep?> = now.map { t ->
        sleepAt(t, context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime, zone)
    }

    /** Android's own battery estimate: empty within 5 hours on battery, or while charging before full. */
    fun power(now: Flow<Long>): Flow<Power?> = now.map { t -> powerNow(t) }

    /** From 19:30 to 20:30, PhonePe when installed and not opened since 19:30 today. */
    fun pay(now: Flow<Long>): Flow<Pay?> =
        now.combine(catalog.apps) { t, apps -> t to apps }.map { (t, apps) ->
            val from = payStart(t, zone)
            val app = apps.firstOrNull { it.pkg == PHONEPE }
            if (from == null || app == null || log.get().launchedSince(PHONEPE, from)) null
            else Pay(app, catalog.actionsOf(app).firstOrNull { looksLikeScan(it.id, it.label) })
        }

    /** The apps left less than five minutes ago, and when. */
    fun justLeft(now: Flow<Long>): Flow<Map<String, Long>> = stays(now).map { justLeftOf(it.now, it.stays) }

    /** Who is waiting, longest first. */
    val waiters: Flow<List<Waiter>> = store.waiting.map { waitersOf(it.values.flatten()) }

    /** Their picture from the notification, or null. */
    suspend fun face(w: Waiter, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { w.note.face?.loadDrawable(context)?.toBitmap(sizePx, sizePx) }.getOrNull()
    }

    private data class Stays(val now: Long, val apps: List<AppEntry>, val stays: List<Stay>)

    /** The stays of the last hours, read again whenever the log got newer ones. */
    private fun stays(now: Flow<Long>): Flow<Stays> = combine(now, catalog.apps, log.get().newestEvent()) { t, apps, _ ->
        val allowed = apps.mapTo(HashSet()) { it.pkg }
        allowed.removeAll(excluded.get())
        Stays(t, apps, staysOf(log.get().eventsBetween(t - STAY_LOOKBACK_MS, t), allowed))
    }

    private fun powerNow(now: Long): Power? {
        val battery = context.getSystemService(BatteryManager::class.java)
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (percent !in 0..100) return null
        val charging = battery.isCharging
        val dischargeMs = if (charging) null else context.getSystemService(PowerManager::class.java).getBatteryDischargePrediction()?.toMillis()
        val chargeMs = if (charging) battery.computeChargeTimeRemaining() else null
        return powerAt(now, percent, charging, dischargeMs, chargeMs)
    }

    private companion object {
        const val PHONEPE = "com.phonepe.app"
    }
}

/** A stretch in front of one app, from [from] to [to]. */
internal data class Stay(val pkg: String, val from: Long, val to: Long)

/** The app left before the long stay. */
internal data class BackPair(val app: Stay, val after: Stay)

/**
 * Stays in front from raw resumed, paused and screen-off events. Packages not in [allowed] are left
 * out; a return to the same app within [MERGE_GAP_MS] is one stay, and screen off always ends one.
 */
internal fun staysOf(events: List<UsageEvent>, allowed: Set<String>): List<Stay> {
    val out = ArrayList<Stay>()
    val epochs = ArrayList<Long>()
    var active: String? = null
    var from = 0L
    var epoch = 0L

    fun add(pkg: String, start: Long, end: Long) {
        var i = out.size - 1
        while (i >= 0) {
            val s = out[i]
            if (s.pkg == pkg && epochs[i] == epoch && start >= s.to && start - s.to <= MERGE_GAP_MS) {
                out[i] = Stay(pkg, s.from, maxOf(s.to, end))
                return
            }
            i--
        }
        out += Stay(pkg, start, end)
        epochs += epoch
    }

    fun close(end: Long, barrier: Boolean) {
        active?.let { pkg ->
            active = null
            if (end > from) add(pkg, from, end)
        }
        if (barrier) epoch++
    }

    for (e in events) {
        when (e.type) {
            UsageEventType.ACTIVITY_RESUMED -> if (e.pkg in allowed && e.pkg != active) {
                close(e.ts, false)
                active = e.pkg
                from = e.ts
            }
            UsageEventType.ACTIVITY_PAUSED -> if (e.pkg == active) close(e.ts, false)
            UsageEventType.SCREEN_NON_INTERACTIVE -> close(e.ts, true)
        }
    }
    return out
}

/**
 * The last stay when it lasted at least 10 minutes and ended less than 30 minutes ago, with the
 * other app spent at least a minute in within the 30 minutes before that stay started.
 */
internal fun backBefore(now: Long, stays: List<Stay>): BackPair? {
    val last = stays.maxByOrNull { it.to } ?: return null
    if (last.to - last.from < LONG_STAY_MS) return null
    val ago = now - last.to
    if (ago < 0 || ago >= RECENT_LEAVE_MS) return null
    val before = stays
        .filter { it.pkg != last.pkg && it.to <= last.from && last.from - it.to <= LAST_OTHER_MS && it.to - it.from >= BEFORE_STAY_MS }
        .maxByOrNull { it.to } ?: return null
    return BackPair(before, last)
}

/** Stays that ended less than [JUST_LEFT_MS] before [now], each package's latest leave. */
internal fun justLeftOf(now: Long, stays: List<Stay>): Map<String, Long> {
    val out = HashMap<String, Long>()
    for (s in stays) {
        val ago = now - s.to
        if (ago >= 0 && ago < JUST_LEFT_MS && s.to > (out[s.pkg] ?: Long.MIN_VALUE)) out[s.pkg] = s.to
    }
    return out
}

/** From 22:00 to 04:00 local time, [alarmTs] when it rings within the next 14 hours. */
internal fun sleepAt(now: Long, alarmTs: Long?, zone: ZoneId): Sleep? {
    val hour = Instant.ofEpochMilli(now).atZone(zone).toLocalTime().hour
    if (hour < 4 || hour >= 22) {
        val alarm = alarmTs ?: return null
        val until = alarm - now
        if (until > 0 && until <= SLEEP_RANGE_MS) return Sleep(alarm)
    }
    return null
}

/** Android's own battery estimate, shown only when useful: within 5 hours of empty, or charging before full. */
internal fun powerAt(now: Long, percent: Int, charging: Boolean, dischargeMs: Long?, chargeMs: Long?): Power? {
    if (charging) {
        if (percent >= 100 || chargeMs == null || chargeMs <= 0) return null
        return Power(percent, true, now + chargeMs)
    }
    if (dischargeMs == null || dischargeMs <= 0 || dischargeMs > POWER_LEFT_MS) return null
    return Power(percent, false, now + dischargeMs)
}

/** Start of today's 19:30 when [now] is in the payment hour, else null. */
internal fun payStart(now: Long, zone: ZoneId): Long? {
    val at = Instant.ofEpochMilli(now).atZone(zone)
    val time = at.toLocalTime()
    if (time < PAY_FROM || time >= PAY_TO) return null
    return at.toLocalDate().atTime(PAY_FROM).atZone(zone).toInstant().toEpochMilli()
}

internal fun looksLikeScan(id: String, label: String): Boolean =
    id.contains("scan", ignoreCase = true) || id.contains("qr", ignoreCase = true) ||
        label.contains("scan", ignoreCase = true) || label.contains("qr", ignoreCase = true)

private val MESSAGE_COUNT = Regex("""\s*(?:\(\d+\s+messages?\)|:\s*\d+\s+new\s+messages?)$""", RegexOption.IGNORE_CASE)

/** The title without a trailing message count, else the package when there is no title. */
internal fun waiterName(note: Note): String =
    note.title?.trim().orEmpty().replace(MESSAGE_COUNT, "").trim().ifEmpty { note.pkg }

/** One waiter per app and name, with their oldest waiting time and newest note; longest waiting first. */
internal fun waitersOf(notes: Collection<Note>): List<Waiter> {
    val groups = LinkedHashMap<Pair<String, String>, MutableList<Note>>()
    for (note in notes) {
        if (!note.person || note.ongoing != null) continue
        val name = waiterName(note)
        groups.getOrPut(note.pkg to name) { ArrayList<Note>() } += note
    }
    return groups.map { (at, group) ->
        Waiter("${at.first}/${at.second}", at.second, group.minOf { it.sinceTs }, group.maxBy { it.postTs })
    }.sortedWith(compareBy<Waiter> { it.sinceTs }.thenBy { it.name }.thenBy { it.key })
}

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
private const val STAY_LOOKBACK_MS = 3 * HOUR_MS
private const val MERGE_GAP_MS = MINUTE_MS
private const val LONG_STAY_MS = 10 * MINUTE_MS
private const val RECENT_LEAVE_MS = 30 * MINUTE_MS
private const val LAST_OTHER_MS = 30 * MINUTE_MS
private const val BEFORE_STAY_MS = MINUTE_MS
private const val JUST_LEFT_MS = 5 * MINUTE_MS
private const val POWER_LEFT_MS = 5 * HOUR_MS
private const val SLEEP_RANGE_MS = 14 * HOUR_MS
private val PAY_FROM = LocalTime.of(19, 30)
private val PAY_TO = LocalTime.of(20, 30)
