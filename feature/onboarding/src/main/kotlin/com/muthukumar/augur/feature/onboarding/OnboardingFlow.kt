package com.muthukumar.augur.feature.onboarding

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AugurNotificationListener
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** First run. [onDone] runs once Augur is the default home and the phone's usage has been read. */
@Composable
fun OnboardingFlow(vm: OnboardingViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberAugurHaptics()
    val step by vm.step.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val denied by vm.runtimeDenied.collectAsStateWithLifecycle()
    val dock by vm.dock.collectAsStateWithLifecycle()
    val firstRead by vm.firstRead.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    // The step that sent the user to Android's settings: coming back with the grant moves on by itself.
    var awaiting by rememberSaveable { mutableIntStateOf(0) }
    // The step they came back to without it.
    var stillOff by rememberSaveable { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.refresh()
        if (awaiting != 0 && !vm.permissions.value.grants(awaiting) && stillOff != awaiting) {
            stillOff = awaiting
            haptics.reject()
        }
    }
    LaunchedEffect(permissions, awaiting, step) {
        // The role dialog's result may land in the other activity: holding the role is enough.
        if (step == Step.HOME && permissions.defaultHome) vm.finish()
        if (awaiting == step && permissions.grants(step)) {
            awaiting = 0
            if (step == Step.NOTIFICATIONS) vm.notificationsAnswered() else vm.go(step + 1)
        }
    }
    LaunchedEffect(ready) {
        // Finishing swaps this screen for home, which must not cut off the hand-over.
        if (ready) withContext(NonCancellable) {
            vm.complete()
            onDone()
        }
    }

    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onRuntimeResult()
        if (vm.permissions.value.grants(Step.PLACES)) vm.go(Step.NOTIFICATIONS) else haptics.reject()
    }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refresh()
        if (vm.permissions.value.defaultHome) vm.finish() else haptics.reject()
    }
    fun openSettings(intent: Intent) {
        awaiting = step
        context.startActivity(intent)
    }
    fun back() {
        if (firstRead == null) vm.go(step - 1)
    }

    BackHandler(enabled = step > Step.WELCOME) { back() }
    OnboardingScreen(
        OnboardingState(step, permissions, denied, stillOff == step, dock, firstRead),
        OnboardingActions(
            onBack = ::back,
            onContinue = {
                when (step) {
                    Step.NOTIFICATIONS -> vm.notificationsAnswered()
                    Step.DOCK -> vm.saveDock()
                    else -> vm.go(step + 1)
                }
            },
            onUsageAccess = { openSettings(appSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, context)) },
            onAllowPlaces = { runtime.launch(Permissions.RUNTIME) },
            onAppSettings = { openSettings(appSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, context)) },
            onNotificationAccess = { openSettings(notificationAccess(context)) },
            onDockApp = { slot, app ->
                haptics.confirm()
                vm.setDock(slot, app)
            },
            onDefaultHome = {
                role.launch(context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
            },
            onReadAgain = vm::read,
            onOpenHome = vm::openHome,
        ),
        vm::icon,
    )
}

/** Whether what [step] asks for is granted. */
internal fun PermissionState.grants(step: Int): Boolean = when (step) {
    Step.USAGE -> usageAccess
    Step.PLACES -> activityRecognition && preciseLocation
    Step.NOTIFICATIONS -> notificationAccess
    else -> false
}

private fun appSettings(action: String, context: Context) = Intent(action).setData(Uri.fromParts("package", context.packageName, null))

private fun notificationAccess(context: Context) = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
    ComponentName(context, AugurNotificationListener::class.java).flattenToString(),
)
