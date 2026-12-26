package com.muthukumar.augur.core.context

import android.app.AlarmManager
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import com.muthukumar.augur.core.data.SettingsStore
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone after he closed the day: grey, dim and quiet, until his alarm. It is a Do Not Disturb rule of Augur's own,
 * so Android shows it and lets him turn it off like any other. Alarms ring, and so do calls from his contacts.
 */
@Singleton
class NightMode @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Whether Android lets Augur turn it on. */
    fun allowed(): Boolean = Simulator.quiet(context) || notifications.isNotificationPolicyAccessGranted

    /** Until when it lasts, while it is on. */
    val until: Flow<Long?> = settings.data.map { it.nightUntilTs.takeIf { ts -> ts > 0 } }.distinctUntilChanged()

    /** When the next alarm rings, or null. */
    fun nextAlarm(): Long? = Simulator.alarm(context) ?: alarms.nextAlarmClock?.triggerTime

    /** False when Android refused. */
    suspend fun begin(untilTs: Long): Boolean {
        if (!allowed() || !turn(true, "Until ${TIME.withZone(zone).format(Instant.ofEpochMilli(untilTs))}")) return false
        settings.updateData { it.toBuilder().setNightUntilTs(untilTs).build() }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, untilTs, morning())
        return true
    }

    /** Colour and sound come back. */
    suspend fun end() {
        if (settings.data.first().nightUntilTs == 0L) return
        turn(false, "Ended")
        alarms.cancel(morning())
        settings.updateData { it.toBuilder().clearNightUntilTs().build() }
    }

    /**
     * Whether it still holds: its time may be over, he may have turned Do Not Disturb off himself or changed his
     * alarm, and Android forgets that it was on when the phone restarts.
     */
    suspend fun check() {
        val s = settings.data.first()
        val until = s.nightUntilTs.takeIf { it > 0 } ?: return
        val now = clock.millis()
        if (until <= now || state(s.nightRule) == Condition.STATE_FALSE) return end()
        val alarm = nextAlarm()?.takeIf { it in now..now + NIGHT_MS } ?: until
        if (alarm != until || state(s.nightRule) != Condition.STATE_TRUE) begin(alarm)
    }

    private fun state(rule: String): Int = if (Simulator.quiet(context)) Condition.STATE_TRUE else notifications.getAutomaticZenRuleState(rule)

    private suspend fun turn(on: Boolean, why: String): Boolean = Simulator.quiet(context) || runCatching {
        val known = settings.data.first().nightRule.takeIf { it.isNotEmpty() && notifications.getAutomaticZenRule(it) != null }
        val id = known ?: if (!on) return true else notifications.addAutomaticZenRule(rule()).also { id -> settings.updateData { it.toBuilder().setNightRule(id).build() } }
        notifications.setAutomaticZenRuleState(id, Condition(CONDITION, why, if (on) Condition.STATE_TRUE else Condition.STATE_FALSE, Condition.SOURCE_USER_ACTION))
    }.isSuccess

    private fun rule(): AutomaticZenRule = AutomaticZenRule.Builder("Night", CONDITION)
        .setType(AutomaticZenRule.TYPE_OTHER)
        .setConfigurationActivity(ComponentName(context, "com.muthukumar.augur.HomeActivity"))
        .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        .setZenPolicy(ZenPolicy.Builder().allowAlarms(true).allowCalls(ZenPolicy.PEOPLE_TYPE_CONTACTS).allowRepeatCallers(true).allowMessages(ZenPolicy.PEOPLE_TYPE_NONE).allowMedia(true).build())
        .setDeviceEffects(ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).setShouldDimWallpaper(true).build())
        .setTriggerDescription("When you close the day, until your alarm")
        .setManualInvocationAllowed(true)
        .build()

    private fun morning(): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, MorningReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private companion object {
        val CONDITION: Uri = Uri.parse("condition://com.muthukumar.augur/night")
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        /** An alarm further away than this isn't for tonight. */
        const val NIGHT_MS = 14L * 60 * 60 * 1000
    }
}

/** His alarm's time: the night is over. */
@AndroidEntryPoint
class MorningReceiver : BroadcastReceiver() {
    @Inject lateinit var night: NightMode
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch { try { night.end() } finally { pending.finish() } }
    }
}
