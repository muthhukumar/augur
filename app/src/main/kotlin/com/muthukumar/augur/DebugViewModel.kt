package com.muthukumar.augur

import android.app.AppOpsManager
import android.app.Application
import android.content.pm.PackageManager
import android.os.Process
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.EventIngestor
import com.muthukumar.augur.core.context.MotionTracker
import com.muthukumar.augur.core.context.PlaceRepository
import com.muthukumar.augur.core.data.LaunchWithContext
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class Permissions(val usageAccess: Boolean, val activityRecognition: Boolean, val preciseLocation: Boolean)

/** State for the M1 debug screen: today's launches with their context, raw events, gaps. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DebugViewModel @Inject constructor(
    private val app: Application,
    private val ingestor: EventIngestor,
    private val placeRepository: PlaceRepository,
    private val motion: MotionTracker,
    log: LogDao,
    placeDao: PlaceDao,
    settings: SettingsStore,
    zone: ZoneId,
) : AndroidViewModel(app) {

    private val dayStart = MutableStateFlow(startOfToday(zone))
    private val _permissions = MutableStateFlow(permissions())
    val permissions: StateFlow<Permissions> = _permissions.asStateFlow()
    private val _lastResult = MutableStateFlow<String?>(null)
    val lastResult: StateFlow<String?> = _lastResult.asStateFlow()

    val launches: StateFlow<List<LaunchWithContext>> =
        dayStart.flatMapLatest { log.launchesSince(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val events: StateFlow<List<UsageEvent>> =
        dayStart.flatMapLatest { log.eventsSince(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val gaps: StateFlow<List<UsageEvent>> = log.gaps().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val places: StateFlow<List<Place>> = placeDao.places().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cursor: StateFlow<Long> = settings.data.map { it.lastIngestedTs }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val motionNow: StateFlow<String> = settings.data.map { it.motion.ifEmpty { "UNKNOWN" } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "UNKNOWN")

    private val zoneId = zone

    /** Spec trigger: the launcher's onResume. In M1 that is this screen's onResume. */
    fun onResume() {
        _permissions.value = permissions()
        dayStart.value = startOfToday(zoneId)
        if (!_permissions.value.usageAccess) return
        viewModelScope.launch {
            val r = runCatching { ingestor.ingest() }
            placeRepository.recluster()
            _lastResult.update {
                r.fold(
                    { "+${it.inserted} events, +${it.launches} launches" + if (it.gap) " · GAP" else "" },
                    { "ingest failed: ${it.message}" },
                )
            }
        }
    }

    fun onPermissionsResult() {
        _permissions.value = permissions()
        motion.register()
    }

    fun label(pkg: String): String = runCatching {
        val pm = app.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString()
    }.getOrDefault(pkg)

    private fun permissions(): Permissions {
        val ops = app.getSystemService(AppOpsManager::class.java)
        val usage = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName) ==
            AppOpsManager.MODE_ALLOWED
        fun has(p: String) = app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return Permissions(
            usageAccess = usage,
            activityRecognition = has(android.Manifest.permission.ACTIVITY_RECOGNITION),
            preciseLocation = has(android.Manifest.permission.ACCESS_FINE_LOCATION),
        )
    }

    private fun startOfToday(zone: ZoneId) = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
}
