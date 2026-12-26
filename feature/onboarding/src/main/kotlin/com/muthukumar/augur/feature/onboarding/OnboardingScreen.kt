package com.muthukumar.augur.feature.onboarding

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.design.AugurIcons
import com.muthukumar.augur.core.design.Card
import dev.tint.Button
import dev.tint.HueMark
import dev.tint.Icon
import dev.tint.IconButton
import dev.tint.Icons
import dev.tint.ListRow
import dev.tint.MarkScene
import dev.tint.StackColumn
import dev.tint.Stage
import dev.tint.StepsHeader
import dev.tint.StopScene
import dev.tint.Text
import dev.tint.TextButton
import dev.tint.TickMark
import dev.tint.Tint
import dev.tint.TintIcon

internal data class OnboardingState(
    val step: Int,
    val permissions: PermissionState,
    /** Android's prompt was answered with something still denied. */
    val denied: Boolean = false,
    /** The user came back from Android's settings without this step's grant. */
    val stillOff: Boolean = false,
    val dock: DockSetup? = null,
    val firstRead: FirstRead? = null,
)

internal class OnboardingActions(
    val onBack: () -> Unit = {},
    val onContinue: () -> Unit = {},
    val onUsageAccess: () -> Unit = {},
    val onAllowPlaces: () -> Unit = {},
    val onAppSettings: () -> Unit = {},
    val onNotificationAccess: () -> Unit = {},
    val onDockApp: (slot: Int, app: AppEntry?) -> Unit = { _, _ -> },
    val onDefaultHome: () -> Unit = {},
    val onReadAgain: () -> Unit = {},
    val onOpenHome: () -> Unit = {},
)

private val StepNames = listOf("Welcome", "App use", "Places", "Notifications", "Dock", "Home")

@Composable
internal fun OnboardingScreen(state: OnboardingState, actions: OnboardingActions, icon: suspend (AppEntry, Int) -> Bitmap?) {
    val c = Tint.colors
    val motion = Tint.motion
    // The dock place being filled, or -1.
    var picking by rememberSaveable { mutableIntStateOf(-1) }
    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = Tint.spacing.page)) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.step > Step.WELCOME && state.firstRead == null) IconButton(Icons.Back, "Back", actions.onBack)
                Text("Augur", style = Tint.type.cardTitle, modifier = Modifier.padding(start = 4.dp))
            }
            StepsHeader(StepNames, state.step - 1, Modifier.padding(top = 4.dp, bottom = 8.dp))
            AnimatedContent(
                state.step,
                Modifier.weight(1f),
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(motion.page()) { dir * it / 6 } + fadeIn(motion.page())) togetherWith
                        (slideOutHorizontally(motion.page()) { -dir * it / 6 } + fadeOut(motion.page()))
                },
                label = "step",
            ) { step ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 20.dp, bottom = 12.dp)) {
                    when (step) {
                        Step.WELCOME -> Welcome()
                        Step.USAGE -> Usage(state)
                        Step.PLACES -> Places(state)
                        Step.NOTIFICATIONS -> Notifications(state)
                        Step.DOCK -> DockStep(state.dock, icon, onPick = { picking = it }, onRemove = { actions.onDockApp(it, null) })
                        else -> Home(state, actions, icon)
                    }
                }
            }
            Column(Modifier.padding(vertical = 12.dp)) { Footer(state, actions) }
        }
        if (state.dock != null) DockPicker(
            visible = state.step == Step.DOCK && picking >= 0,
            dock = state.dock,
            icon = icon,
            onPick = {
                actions.onDockApp(picking, it)
                picking = -1
            },
            onClose = { picking = -1 },
        )
    }
}

/** The step's one action, and the way past it when there is one. The first read needs neither. */
@Composable
private fun ColumnScope.Footer(state: OnboardingState, actions: OnboardingActions) {
    val granted = state.permissions.grants(state.step)
    val (label, action) = when (state.step) {
        Step.WELCOME -> "Get started" to actions.onContinue
        Step.USAGE -> if (granted) "Continue" to actions.onContinue else "Open usage access" to actions.onUsageAccess
        Step.PLACES -> when {
            granted -> "Continue" to actions.onContinue
            state.denied -> "Open app settings" to actions.onAppSettings
            else -> "Allow both" to actions.onAllowPlaces
        }
        Step.NOTIFICATIONS -> if (granted) "Continue" to actions.onContinue else "Open notification access" to actions.onNotificationAccess
        Step.DOCK -> "Continue" to actions.onContinue
        else -> if (state.permissions.defaultHome) return else "Set as home app" to actions.onDefaultHome
    }
    Button(label, action, Modifier.fillMaxWidth(), enabled = state.step != Step.DOCK || state.dock != null)
    if (state.step == Step.NOTIFICATIONS && !granted) {
        TextButton("Skip", actions.onContinue, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
    }
}

@Composable
internal fun Words(eyebrow: String, title: String, body: String) {
    val c = Tint.colors
    Text(eyebrow, style = Tint.type.label, color = c.ink2)
    Text(title, style = Tint.type.largeTitle, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
    Text(body, style = Tint.type.body, color = c.ink2, modifier = Modifier.padding(top = 10.dp, bottom = 20.dp))
}

@Composable
private fun Welcome() {
    Words("What it does", "Your next app, one tap away", "Augur learns which app you open when and where, and has the next one waiting on your home screen.")
    Card { TilesPicture() }
    Spacer(Modifier.height(Tint.spacing.gap))
    StackColumn(1) {
        ListRow(
            "No internet access",
            subtitle = "Augur can't send anything anywhere. What it learns stays on this phone, encrypted.",
            subtitleLines = 6,
            leading = { HueMark(150f, Icons.Lock) },
        )
    }
}

@Composable
private fun Usage(state: OnboardingState) {
    val on = state.permissions.usageAccess
    Words(
        "Required", "Which apps you open, and when",
        if (on) "Usage access is on. This is what Augur learns from."
        else "This is what Augur learns from. Android opens its settings: turn on “Permit usage access” for Augur, then come back.",
    )
    Card { UsagePicture() }
    Spacer(Modifier.height(Tint.spacing.gap))
    StackColumn(1) {
        PermissionRow(
            "Usage access", Icons.Clock, 265f, on, state.stillOff,
            why = "Without it there is nothing to suggest.",
            fix = "Still off. Find Augur in Android's list and turn on “Permit usage access”.",
        )
    }
}

@Composable
private fun Places(state: OnboardingState) {
    val activity = state.permissions.activityRecognition
    val location = state.permissions.preciseLocation
    val denied = state.denied && !(activity && location)
    if (denied) {
        Words(
            "Required",
            when {
                location -> "Physical activity is still off"
                activity -> "Precise location is still off"
                else -> "Two things are still off"
            },
            "Android won't ask again, so turn ${if (activity || location) "it" else "them"} on in Augur's app settings. Then come back: Augur moves on by itself.",
        )
        val steps = buildList {
            add("Tap Permissions.")
            if (!location) add("Tap Location. Choose “Allow only while using the app” and turn on “Use precise location”.")
            if (!activity) add("Tap Physical activity. Choose “Allow”.")
        }
        StackColumn(steps.size) { NumberedRow(it + 1, steps[it]) }
    } else {
        Words(
            "Required", "Where you are, and how you move",
            if (activity && location) "Both are on. Augur can tell your places apart, and walking from driving."
            else "You open different apps at work, at home and on the way. Android asks for two things: allow both, and keep location on “Precise”.",
        )
        Card { PlacesPicture() }
    }
    Spacer(Modifier.height(Tint.spacing.gap))
    StackColumn(2) {
        if (it == 0) PermissionRow(
            "Precise location", AugurIcons.Place, 35f, location, denied,
            why = "Tells your places apart. Read only while home is on screen.",
            fix = "Off. Augur can't tell your places apart.",
        ) else PermissionRow(
            "Physical activity", AugurIcons.Walk, 150f, activity, denied,
            why = "Tells walking from driving.",
            fix = "Off. Augur can't tell walking from driving.",
        )
    }
}

@Composable
private fun Notifications(state: OnboardingState) {
    val on = state.permissions.notificationAccess
    Words(
        "Optional", "What's waiting for you",
        if (on) "Notification access is on. Home shows how many each app has, what they say when you hold the app, and the music that plays."
        else "Home can show how many notifications each app has, what they say when you hold the app, and the music that plays, with its controls. Turn on access for Augur, then come back.",
    )
    Card { NotificationsPicture() }
    Spacer(Modifier.height(Tint.spacing.gap))
    StackColumn(1) {
        PermissionRow(
            "Notifications", Icons.Bell, 320f, on, state.stillOff,
            why = "The words are never stored. Augur keeps which app, when, and a scrambled code for the sender.",
            fix = "Still off. Turn on access for Augur, or skip this: everything else works without it.",
        )
    }
}

@Composable
private fun Home(state: OnboardingState, actions: OnboardingActions, icon: suspend (AppEntry, Int) -> Bitmap?) {
    if (state.permissions.defaultHome) Words(
        "Last step", "Getting home ready",
        "Augur is your home app now. It reads what this phone already knows about your app use, so home isn't empty.",
    ) else Words(
        "Last step", "Make Augur your home screen",
        "Android asks which home app to use. Pick Augur. You can change it back in Android's settings at any time.",
    )
    Card {
        Stage(state.firstRead, rest = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { HomePicture() } }) { read ->
            when (read) {
                FirstRead.Reading -> MarkScene("Reading the last 30 days", "How long each app was open, from Android's own record.") {
                    HueMark(265f, Icons.Clock, size = 72.dp)
                }
                is FirstRead.Found -> FoundScene(read, icon)
                FirstRead.Failed -> StopScene(
                    "Couldn't save your app use",
                    "Augur read it but couldn't keep it. Home works without it: Augur then learns from what you open from now on.",
                    "Try again", actions.onReadAgain, other = "Open home", onOther = actions.onOpenHome,
                )
            }
        }
    }
}

@Composable
private fun FoundScene(read: FirstRead.Found, icon: suspend (AppEntry, Int) -> Bitmap?) {
    val openings = read.openings
    MarkScene(
        when (read.apps) {
            0 -> "No app use on record yet"
            1 -> "1 app found"
            else -> "%,d apps found".format(read.apps)
        },
        when {
            openings == null -> "Now reading when you opened them, over the last 7 days."
            openings == 0 -> "Augur learns as you open apps. Home is next."
            else -> "%,d openings read. Home is next.".format(openings)
        },
    ) {
        if (read.most.isEmpty()) HueMark(265f, Icons.Clock, size = 72.dp) else UsageBars(read.most, read.msADay, icon)
    }
}

/** The green of a permission that is on. */
private const val ON_HUE = 150f

/** What a step asks for, and whether it is on. After an attempt that left it off ([failed]) it says how to [fix] it. */
@Composable
private fun PermissionRow(title: String, icon: TintIcon, hue: Float, on: Boolean, failed: Boolean, why: String, fix: String) {
    val c = Tint.colors
    ListRow(
        title,
        subtitle = if (!on && failed) fix else why,
        subtitleLines = 8,
        leading = { HueMark(hue, icon) },
        trailing = {
            val p = c.hue(ON_HUE)
            if (on) Box(Modifier.size(28.dp).clip(CircleShape).background(p.accent).semantics { contentDescription = "On" }, contentAlignment = Alignment.Center) {
                TickMark(1f, p.onAccent, Modifier.size(18.dp))
            } else if (failed) Icon(Icons.Warn, tint = c.error, contentDescription = "Off")
        },
    )
}

@Composable
private fun NumberedRow(number: Int, text: String) {
    Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Tint.colors.surface2), contentAlignment = Alignment.Center) {
            Text("$number", style = Tint.type.label)
        }
        Text(text, style = Tint.type.body, modifier = Modifier.padding(start = 14.dp).weight(1f))
    }
}
