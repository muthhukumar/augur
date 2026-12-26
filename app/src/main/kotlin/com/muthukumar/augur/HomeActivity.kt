package com.muthukumar.augur

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Trace
import android.provider.Settings
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.muthukumar.augur.core.context.HomeVisibility
import com.muthukumar.augur.core.context.simulatorWallpaper
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.core.design.HomeLegibility
import com.muthukumar.augur.core.design.HomeTextChoice
import com.muthukumar.augur.feature.home.Cover
import com.muthukumar.augur.feature.home.Door
import com.muthukumar.augur.feature.home.HomeActions
import com.muthukumar.augur.feature.home.HomeScreen
import com.muthukumar.augur.feature.home.HomeViewModel
import com.muthukumar.augur.feature.home.Missing
import com.muthukumar.augur.feature.onboarding.OnboardingFlow
import com.muthukumar.augur.feature.onboarding.OnboardingViewModel
import com.muthukumar.augur.feature.settings.SettingsLinks
import com.muthukumar.augur.feature.settings.SettingsPage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The default home. Onboarding until that is done, then home. Back never leaves home; the Home button
 * while home is up closes what covers it.
 */
@AndroidEntryPoint
class HomeActivity : ComponentActivity(), HomeActions {
    @Inject lateinit var homeVisibility: HomeVisibility
    @Inject lateinit var settings: SettingsStore

    private val vm: HomeViewModel by viewModels()
    private val onboarding: OnboardingViewModel by viewModels()

    /** The widget Android is asking about, or that is setting itself up before it goes on home. */
    private data class Pending(val id: Int, val info: AppWidgetProviderInfo)
    private var pending: Pending? = null

    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val p = pending ?: return@registerForActivityResult
        if (r.resultCode == Activity.RESULT_OK) setUpOrAdd(p) else refuse(p)
    }

    private val contacts = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.contactsAnswered()
        // Refused for good: Android no longer asks, so its page for Augur is the only way.
        if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) start(appPage())
    }

    private val people = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        vm.contactsAnswered()
        if (answers.any { (p, granted) -> !granted && !shouldShowRequestPermissionRationale(p) }) start(appPage())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = clear, navigationBarStyle = clear)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit // Home is the bottom of the stack.
        })
        openRequested(intent)
        simulatorWallpaper(this)?.let(window::setBackgroundDrawable)
        val onboarded = settings.data.map { it.onboarded }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        val textChoice = settings.data.map { HomeTextChoice.entries.getOrElse(it.wallpaper.homeText) { HomeTextChoice.AUTO } }
            .stateIn(lifecycleScope, SharingStarted.Eagerly, HomeTextChoice.AUTO)
        watchWallpaperColors()
        setContent {
            val done by onboarded.collectAsStateWithLifecycle()
            val ready by vm.ready.collectAsStateWithLifecycle()
            val colors by wallColors.collectAsStateWithLifecycle()
            val choice by textChoice.collectAsStateWithLifecycle()
            val cover by vm.cover.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val tone = remember(colors, choice, systemDark) {
                HomeLegibility.of(
                    choice,
                    colors?.let { (it.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0 },
                    colors?.primaryColor?.toArgb()?.let(HomeLegibility::luminance),
                    systemDark,
                )
            }
            // The bars' icons read against the wallpaper, or against the page that covers it.
            val darkIcons = if (done == true && cover == Cover.None) !tone.lightText else !systemDark
            LaunchedEffect(darkIcons) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = darkIcons
                    isAppearanceLightNavigationBars = darkIcons
                }
            }
            when (done) {
                null -> Unit
                false -> AugurTheme { OnboardingFlow(onboarding, onDone = vm::onResume) }
                true -> if (ready) HomeScreen(vm, this, tone)
            }
        }
    }

    /** The wallpaper's colours: read once off the main thread, then on every change. */
    private val wallColors = MutableStateFlow<WallpaperColors?>(null)
    private val colorsListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if ((which and WallpaperManager.FLAG_SYSTEM) != 0) wallColors.value = colors
    }

    private fun watchWallpaperColors() {
        val wm = WallpaperManager.getInstance(this)
        wm.addOnColorsChangedListener(colorsListener, Handler(mainLooper))
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()?.let { wallColors.compareAndSet(null, it) }
        }
    }

    override fun onDestroy() {
        WallpaperManager.getInstance(this).removeOnColorsChangedListener(colorsListener)
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        homeVisibility.onStart() // Wi-Fi and location are read only while home is visible
        vm.widgetHost.startListening()
    }

    override fun onStop() {
        super.onStop()
        homeVisibility.onStop()
        vm.widgetHost.stopListening()
        vm.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Macrobenchmark: onResume → the next frame committed.
        Trace.beginAsyncSection("Augur.returnHome", 0)
        window.decorView.viewTreeObserver.registerFrameCommitCallback {
            Trace.endAsyncSection("Augur.returnHome", 0)
            vm.firstFrameDrawn()
        }
        vm.onResume()
        sendWallpaperBand()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (openRequested(intent)) return
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) vm.homePressed()
    }

    /** Settings can send you here with the widget picker open. */
    private fun openRequested(intent: Intent): Boolean {
        if (intent.getStringExtra(SettingsLinks.EXTRA_OPEN) != SettingsLinks.OPEN_WIDGET_PICKER) return false
        intent.removeExtra(SettingsLinks.EXTRA_OPEN)
        vm.show(Cover.Widgets)
        return true
    }

    // ---------------------------------------------------------------- widgets

    override fun addWidget(info: AppWidgetProviderInfo) {
        val p = Pending(vm.widgetHost.allocate(), info)
        pending = p
        if (vm.widgetHost.bindIfAllowed(p.id, info)) setUpOrAdd(p) else bind.launch(vm.widgetHost.bindIntent(p.id, info))
    }

    private fun setUpOrAdd(p: Pending) {
        val asks = p.info.configure != null && p.info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL == 0
        if (asks) runCatching { vm.widgetHost.configure(this, p.id, REQUEST_SET_UP) }.onFailure { refuse(p) }
        else { pending = null; vm.added(p.id, p.info) }
    }

    override fun setUpWidget(id: Int) {
        runCatching { vm.widgetHost.configure(this, id, REQUEST_SET_UP) }.onFailure { vm.say("That widget couldn't open its set-up") }
    }

    @Deprecated("AppWidgetHost.startAppWidgetConfigureActivityForResult reports here.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // Nothing is pending when a widget already on home was set up again.
        val p = pending?.takeIf { requestCode == REQUEST_SET_UP } ?: return
        pending = null
        val answered = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, p.id) ?: p.id
        if (resultCode == Activity.RESULT_OK && answered == p.id) vm.added(p.id, p.info) else vm.widgetHost.delete(p.id)
    }

    private fun refuse(p: Pending) {
        pending = null
        vm.widgetHost.delete(p.id)
        vm.refused(p.info)
        window.decorView.performHapticFeedback(HapticFeedbackConstants.REJECT)
    }

    // ---------------------------------------------------------------- leaving home

    private fun appPage() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

    override fun fix(missing: Missing) {
        start(if (missing == Missing.USAGE) Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", packageName, null)) else appPage())
    }

    override fun askForContacts() = contacts.launch(Manifest.permission.READ_CONTACTS)
    override fun askForPeople() = people.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE))

    /** Android has no public call for this; without it a swipe down does nothing. */
    @SuppressLint("WrongConstant")
    override fun showNotifications() {
        runCatching { Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar")) }
    }

    override fun open(door: Door) {
        val page = when (door) {
            Door.SETTINGS -> SettingsPage.Hub
            Door.LEARNED -> SettingsPage.Learned
            Door.WALLPAPER -> SettingsPage.Wallpaper
            Door.PLACES -> SettingsPage.Places
            Door.LOG -> SettingsPage.Log
        }
        startActivity(SettingsActivity.intent(this, page))
    }

    override fun start(intent: Intent): Boolean = runCatching { startActivity(intent) }.onFailure { Log.w("AugurHome", "no activity for $intent", it) }.isSuccess

    // ---------------------------------------------------------------- the wallpaper

    /** Sent again on resume: a new wallpaper starts without it. */
    private var wallpaperBand: Pair<Int, Int>? = null

    override fun wallpaperSpace(top: Int, bottom: Int) {
        wallpaperBand = top to bottom
        sendWallpaperBand()
    }

    private fun sendWallpaperBand() {
        val (top, bottom) = wallpaperBand ?: return
        val token = window.decorView.windowToken ?: return
        runCatching { WallpaperManager.getInstance(this).sendWallpaperCommand(token, RhythmWallpaperService.FREE_SPACE, top, bottom, 0, null) }
    }

    private companion object { const val REQUEST_SET_UP = 41 }
}
