package com.muthukumar.augur.core.context

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class PermissionState(
    val usageAccess: Boolean,
    val activityRecognition: Boolean,
    val preciseLocation: Boolean,
    val notificationAccess: Boolean,
    val defaultHome: Boolean,
    // All optional: each only turns on what needs it.
    val lockService: Boolean = false,
    val dndAccess: Boolean = false,
    val writeSettings: Boolean = false,
    val calendar: Boolean = false,
    val contacts: Boolean = false,
    val callLog: Boolean = false,
    val phone: Boolean = false,
)

@Singleton
class Permissions @Inject constructor(@ApplicationContext private val context: Context) {
    fun read(): PermissionState {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val usage = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
        fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        val nm = context.getSystemService(NotificationManager::class.java)
        val listener = ComponentName(context, AugurNotificationListener::class.java)
        val roles = context.getSystemService(RoleManager::class.java)
        return PermissionState(
            usageAccess = usage,
            activityRecognition = has(Manifest.permission.ACTIVITY_RECOGNITION),
            preciseLocation = has(Manifest.permission.ACCESS_FINE_LOCATION),
            notificationAccess = nm.isNotificationListenerAccessGranted(listener),
            defaultHome = roles.isRoleAvailable(RoleManager.ROLE_HOME) && roles.isRoleHeld(RoleManager.ROLE_HOME),
            lockService = AugurLockService.running || has(Manifest.permission.WRITE_SECURE_SETTINGS) ||
                context.getSystemService(android.app.admin.DevicePolicyManager::class.java)
                    .isAdminActive(ComponentName(context, AugurAdminReceiver::class.java)),
            dndAccess = nm.isNotificationPolicyAccessGranted,
            writeSettings = android.provider.Settings.System.canWrite(context),
            calendar = has(Manifest.permission.READ_CALENDAR),
            contacts = has(Manifest.permission.READ_CONTACTS),
            callLog = has(Manifest.permission.READ_CALL_LOG),
            phone = has(Manifest.permission.CALL_PHONE),
        )
    }

    companion object {
        val RUNTIME = arrayOf(
            Manifest.permission.ACTIVITY_RECOGNITION,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
