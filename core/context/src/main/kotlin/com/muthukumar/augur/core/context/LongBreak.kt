package com.muthukumar.augur.core.context

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.UsageEventType
import com.muthukumar.augur.engine.Break
import com.muthukumar.augur.engine.Breaks
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/**
 * The phone was locked for so long that what he did before is over, and he comes back to something new. How long that is,
 * [after], comes from his own log.
 */
@Singleton
class LongBreak @Inject constructor(
    @ApplicationContext private val context: Context, private val log: LogDao, private val clock: Clock, @AppScope private val scope: CoroutineScope,
) {
    private val _after = MutableStateFlow(Breaks.USUAL_MS)
    val after: StateFlow<Long> = _after.asStateFlow()
    private var learnedAt = 0L

    /** The screen comes on after a long break. Once for each time it does, until the unlock. */
    val over: Flow<Unit> = callbackFlow {
        learn()
        val now = Break()
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val at = SystemClock.elapsedRealtime()
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> { now.screenOff(at); learn() }
                    Intent.ACTION_SCREEN_ON -> if (now.screenOn(at, keyguard.isKeyguardLocked) >= after.value) trySend(Unit)
                    Intent.ACTION_USER_PRESENT -> now.unlocked(at)
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) })
        awaitClose { context.unregisterReceiver(receiver) }
    }

    /** Once a day is enough. */
    private fun learn() {
        val now = clock.millis()
        if (now - learnedAt < DAY_MS) return
        learnedAt = now
        scope.launch {
            val one = Break()
            val breaks = log.locks(now - LEARNED_DAYS * DAY_MS).mapNotNull { if (it.type == UsageEventType.KEYGUARD_HIDDEN) one.unlocked(it.ts).takeIf { ms -> ms > 0 } else { one.screenOff(it.ts); null } }
            _after.value = Breaks.long(breaks) ?: Breaks.USUAL_MS
        }
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val LEARNED_DAYS = 14
    }
}
