package com.muthukumar.augur.core.context

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import com.muthukumar.augur.core.data.LogDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** An app on its way onto the phone. [progress] is what its installer reports, 0 to 1; [bytes] its size when known. */
data class Installing(val session: Int, val label: String?, val icon: Bitmap?, val progress: Float, val bytes: Long?)

/** The apps being installed now, and the ones that arrived lately and haven't been opened. Updates aren't news. */
@Singleton
class InstallWatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AppCatalog,
    private val log: dagger.Lazy<LogDao>,
    private val clock: Clock,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val _installing = MutableStateFlow(Simulator.installing(context))
    val installing: StateFlow<List<Installing>> = _installing.asStateFlow()
    private var watching = false

    /** Only the default home hears about other apps' installs, so this is tried again each time home shows until it works. */
    fun start() {
        if (watching || !catalog.canReadShortcuts()) return
        watching = runCatching {
            launcherApps.registerPackageInstallerSessionCallback(context.mainExecutor, object : PackageInstaller.SessionCallback() {
                override fun onCreated(sessionId: Int) = read()
                override fun onBadgingChanged(sessionId: Int) = read()
                override fun onActiveChanged(sessionId: Int, active: Boolean) = read()
                override fun onProgressChanged(sessionId: Int, progress: Float) = read()
                override fun onFinished(sessionId: Int, success: Boolean) = read()
            })
        }.isSuccess
        if (watching) read()
    }

    private fun read() {
        val sessions = runCatching { launcherApps.allPackageInstallerSessions }.getOrDefault(emptyList())
        _installing.value = sessions
            .filter { s -> s.isActive && s.appPackageName?.let { catalog.find(it) == null } == true }
            .map { Installing(it.sessionId, it.appLabel?.toString()?.ifBlank { null }, it.appIcon, it.progress, it.size.takeIf { b -> b > 0 }) }
    }

    /** Apps added in the last day and never opened, newest first. [now] ticks while home is up, so one ages out. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun fresh(now: Flow<Long>): Flow<List<AppEntry>> = now.flatMapLatest { t ->
        combine(log.get().newApps(t - FRESH_MS), catalog.apps) { added, apps -> added.mapNotNull { n -> apps.firstOrNull { it.pkg == n.pkg } } }
    }

    private companion object { const val FRESH_MS = 24L * 60 * 60 * 1000 }
}
