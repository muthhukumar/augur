package com.muthukumar.augur.core.context

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

/**
 * Declared in the manifest; Android binds it only after the user grants notification access
 * (onboarding step 4). M2 uses it for one thing: a notification removed with `REASON_CLICK`
 * leaves a marker, so the app it opens is logged as a `NOTIFICATION` launch. It never reads
 * notification content. The notification boost (M5) adds `NotificationEvent` rows here.
 */
@AndroidEntryPoint
class AugurNotificationListener : NotificationListenerService() {
    @Inject lateinit var log: LogDao
    @Inject lateinit var clock: Clock
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (reason != REASON_CLICK) return
        val ts = clock.millis()
        val pkg = sbn.packageName
        scope.launch { log.insertEvent(UsageEvent(0, ts, pkg, null, UsageEventType.NOTIFICATION_CLICK, 0)) }
    }
}
