package com.muthukumar.augur.feature.settings

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AugurNotificationListener
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.design.Card
import com.muthukumar.augur.core.design.Label
import dev.tint.Badge
import dev.tint.Button
import dev.tint.HueMark
import dev.tint.MessageKind
import dev.tint.StackColumn
import dev.tint.Text
import dev.tint.Tint

@Composable
internal fun PermissionsPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val state by vm.permissions.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        vm.refreshPermissions()
        // Android no longer asks after two refusals; its own page for the app is the way then.
        val refused = answers.filterValues { !it }.keys
        if (refused.isNotEmpty() && refused.none { activity?.shouldShowRequestPermissionRationale(it) == true }) context.open(context.ownPage(Settings.ACTION_APPLICATION_DETAILS_SETTINGS))
    }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refreshPermissions() }
    PermissionsContent(state, onBack) { grant ->
        when (grant) {
            Grant.USAGE -> context.open(context.ownPage(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            Grant.HOME -> askRole.launch(context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
            // Android wants the rough location asked for along with the precise one.
            Grant.LOCATION -> ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            Grant.ACTIVITY -> ask.launch(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION))
            Grant.NOTIFICATIONS -> context.open(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, AugurNotificationListener::class.java).flattenToString()),
            )
            Grant.CALENDAR -> ask.launch(arrayOf(Manifest.permission.READ_CALENDAR))
            Grant.CONTACTS -> ask.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            Grant.CALLS -> ask.launch(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE))
            Grant.LOCK -> context.open(vm.lockIntent())
            Grant.DND -> context.open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            Grant.SYSTEM_SETTINGS -> context.open(context.ownPage(Settings.ACTION_MANAGE_WRITE_SETTINGS))
        }
    }
}

private fun Context.ownPage(action: String) = Intent(action, Uri.parse("package:$packageName"))

@Composable
internal fun PermissionsContent(state: PermissionState, onBack: () -> Unit = {}, onAllow: (Grant) -> Unit = {}) = SettingsFrame("Permissions", onBack) {
    val off = state.off()
    val on = state.on()
    item("all") { AllGrants(state, on.size) }
    if (off.isNotEmpty()) item("off") {
        Column {
            Label("Off")
            StackColumn(off.size) { GrantTile(off[it], on = false) { onAllow(off[it]) } }
        }
    }
    if (on.isNotEmpty()) item("on") {
        Column {
            Label("On")
            StackColumn(on.size) { GrantTile(on[it], on = true) {} }
        }
    }
}

/** All of them at a glance: in colour when on, faded when off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllGrants(state: PermissionState, on: Int) = Card {
    FlowRow(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Grant.entries.forEach { HueMark(it.hue, it.icon, Modifier.graphicsLayer { alpha = if (state.has(it)) 1f else .28f }) }
    }
    Text("$on of ${Grant.entries.size} on", style = Tint.type.cardTitle, modifier = Modifier.padding(top = 16.dp))
    Text(
        "What Augur reads stays on this phone. It has no internet access.",
        style = Tint.type.caption, color = Tint.colors.ink2, modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun GrantTile(grant: Grant, on: Boolean, onAllow: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    val c = Tint.colors
    HueMark(grant.hue, grant.icon)
    Column(Modifier.weight(1f)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(grant.title, style = Tint.type.rowStrong, modifier = Modifier.weight(1f))
                if (on) Badge("On", MessageKind.Success.hue)
                else if (grant.needed) Badge("Needed", MessageKind.Warning.hue)
                else Badge("Off", 0f)
            }
            Text(grant.use, style = Tint.type.caption, color = c.ink2, modifier = Modifier.padding(top = 4.dp))
            Text("Without it, ${grant.without}", style = Tint.type.caption, color = if (on) c.ink2 else c.ink, modifier = Modifier.padding(top = 4.dp))
        }
        if (!on) Button("Turn on", onAllow, Modifier.padding(top = 12.dp), small = true)
    }
}
