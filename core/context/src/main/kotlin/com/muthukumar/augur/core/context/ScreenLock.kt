package com.muthukumar.augur.core.context

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.muthukumar.augur.core.data.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** How Augur locks the screen. Stored as the ordinal (`TileSettings.lock_method`). */
enum class LockMethod {
    ACCESSIBILITY, DEVICE_ADMIN;

    companion object {
        fun of(stored: Int): LockMethod = entries.getOrElse(stored) { ACCESSIBILITY }
    }
}

/**
 * Locking the screen, two ways, because each costs something:
 * - [LockMethod.ACCESSIBILITY]: fingerprint and face unlock keep working, but some banking and
 *   payment apps refuse to run while any accessibility service is on. With `WRITE_SECURE_SETTINGS`
 *   (granted once over adb) the service is on only for the moment of locking, so they never see it.
 * - [LockMethod.DEVICE_ADMIN]: no accessibility service at all; Android then asks for the PIN at
 *   the next unlock.
 */
@Singleton
class ScreenLock @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
) {
    private val policy get() = context.getSystemService(DevicePolicyManager::class.java)
    private val admin get() = ComponentName(context, AugurAdminReceiver::class.java)

    suspend fun method(): LockMethod = LockMethod.of(settings.data.first().tiles.lockMethod)

    /** The accessibility service can be switched on just for the moment of locking. */
    val onDemand: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun ready(m: LockMethod): Boolean = when (m) {
        LockMethod.ACCESSIBILITY -> AugurLockService.running || onDemand
        LockMethod.DEVICE_ADMIN -> policy.isAdminActive(admin)
    }

    suspend fun lock(): Boolean = when (method()) {
        LockMethod.ACCESSIBILITY -> AugurLockService.lock() || (onDemand && AugurLockService.lockOnce(context))
        LockMethod.DEVICE_ADMIN -> runCatching { policy.lockNow() }.isSuccess
    }

    /** The system screen that turns [m] on. */
    fun grantIntent(m: LockMethod): Intent = when (m) {
        // The per-service details page is a system-only action; the list is the closest public one.
        LockMethod.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        LockMethod.DEVICE_ADMIN -> Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, context.getString(R.string.device_admin_explanation))
    }

    suspend fun use(m: LockMethod) {
        settings.updateData { it.toBuilder().setTiles(it.tiles.toBuilder().setLockMethod(m.ordinal)).build() }
        tidy()
    }

    /** Leaves on only what the chosen method needs. Cheap; called on every return home. */
    suspend fun tidy() {
        val m = method()
        if (m == LockMethod.DEVICE_ADMIN || onDemand) AugurLockService.turnOff()
        if (m == LockMethod.ACCESSIBILITY && policy.isAdminActive(admin)) runCatching { policy.removeActiveAdmin(admin) }
    }
}

/**
 * Locks the screen with `GLOBAL_ACTION_LOCK_SCREEN`, so biometric unlock keeps working. It reads no
 * events and no window content. The user turns it on in Accessibility settings, or Augur does for
 * one lock at a time ([lockOnce]).
 */
class AugurLockService : AccessibilityService() {
    override fun onServiceConnected() {
        instance = this
        val asked = lockAskedAt
        lockAskedAt = 0L
        if (asked != 0L && SystemClock.elapsedRealtime() - asked < ASK_VALID_MS) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            // Off again as soon as the lock has gone through.
            Handler(Looper.getMainLooper()).postDelayed({ disableSelf() }, OFF_AFTER_MS)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        @Volatile private var instance: AugurLockService? = null
        @Volatile private var lockAskedAt = 0L
        private const val ASK_VALID_MS = 5_000L
        private const val OFF_AFTER_MS = 300L

        val running: Boolean get() = instance != null
        fun lock(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false

        /** Switches the service on (needs `WRITE_SECURE_SETTINGS`); it locks once connected and switches off. */
        fun lockOnce(context: Context): Boolean = runCatching {
            val resolver = context.contentResolver
            val me = ComponentName(context, AugurLockService::class.java).flattenToString()
            val others = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty().split(':').filter { it.isNotEmpty() && it != me }
            // A stale entry (the process was killed) doesn't rebind by itself: take it out first.
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
            lockAskedAt = SystemClock.elapsedRealtime()
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (others + me).joinToString(":"))
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }.isSuccess

        fun turnOff() {
            if (lockAskedAt == 0L) instance?.disableSelf()
        }
    }
}

/** The device-admin way to lock ([LockMethod.DEVICE_ADMIN]): only the force-lock policy. */
class AugurAdminReceiver : DeviceAdminReceiver()
