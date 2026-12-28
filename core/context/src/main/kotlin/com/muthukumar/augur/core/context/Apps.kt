package com.muthukumar.augur.core.context

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.PackageChange
import com.muthukumar.augur.core.data.PackageEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.time.Clock
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/** One launchable activity, from `LauncherApps.getActivityList()`. */
data class AppEntry(
    val pkg: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val installedTs: Long,
) {
    /** Stable key for lists and icon caching. */
    val key: String get() = "${component.flattenToShortString()}#${user.hashCode()}"
}

/** One app shortcut (`pkg/shortcutId`), from `LauncherApps.getShortcuts()`. */
data class ShortcutEntry(
    val pkg: String,
    val id: String,
    val label: String,
    val appLabel: String,
    val user: UserHandle,
    internal val info: ShortcutInfo,
    /** Step 5 idea 3: a cached conversation shortcut, i.e. a person in a messaging app. */
    val person: Boolean = false,
) {
    val key: String get() = "$pkg/$id#${user.hashCode()}"
    /** The engine's candidate key. */
    val candKey: String get() = "$pkg/$id"
    /** When the app last changed it (a person's conversation: their last message, roughly). */
    val changedTs: Long get() = info.lastChangedTimestamp
}

/**
 * Every launchable activity across the user's profiles, kept current through
 * `LauncherApps.Callback`. Augur itself is left out (spec: candidates exclude Augur).
 */
@Singleton
class AppCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
    /** Lazy: opening the encrypted database must not hold up the app list. */
    private val log: dagger.Lazy<LogDao>,
    private val clock: Clock,
    @AppScope private val scope: CoroutineScope,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val collator = Collator.getInstance()
    /** Room for every app at search's size and the few home shows; search keeps the same pictures in its own memory. */
    private val icons = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val noSigns = Collections.synchronizedSet(HashSet<String>())

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    /** Sorted A–Z by label. */
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    init {
        launcherApps.registerCallback(
            object : LauncherApps.Callback() {
                override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName, PackageChange.REMOVED)
                override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName, PackageChange.ADDED)
                // Also called when an app switches one of its own parts on or off: only a fresh update counts as one.
                override fun onPackageChanged(packageName: String, user: UserHandle) =
                    if (updatedJustNow(packageName)) changed(packageName, PackageChange.UPDATED) else refresh(packageName)
                override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh(*packageNames)
                override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh(*packageNames)
                override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
                    shortcutCache = null
                    peopleCache = null
                }
            },
            Handler(Looper.getMainLooper()),
        )
        refresh()
    }

    private fun changed(pkg: String, change: PackageChange) {
        val now = clock.millis()
        scope.launch { runCatching { log.get().insertPackageEvent(PackageEvent(0, now, pkg, change)) } }
        refresh(pkg)
    }

    private fun updatedJustNow(pkg: String): Boolean = runCatching {
        clock.millis() - context.packageManager.getPackageInfo(pkg, 0).lastUpdateTime < UPDATE_WINDOW_MS
    }.getOrDefault(false)

    /**
     * The apps made for listening: they say they are audio apps, or offer their music to cars and
     * assistants without saying they are anything else (a video app says so).
     */
    @Volatile var players: Set<String> = emptySet()
        private set

    private fun loadPlayers(apps: List<AppEntry>): Set<String> {
        val pm = context.packageManager
        val offer = pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0).mapTo(HashSet()) { it.serviceInfo.packageName }
        return apps.map { it.pkg }.filterTo(HashSet()) { pkg ->
            when (runCatching { pm.getApplicationInfo(pkg, 0).category }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)) {
                ApplicationInfo.CATEGORY_AUDIO -> true
                ApplicationInfo.CATEGORY_UNDEFINED -> pkg in offer
                else -> false
            }
        }
    }

    @Volatile private var shortcutCache: List<ShortcutEntry>? = null
    @Volatile private var peopleCache: List<ShortcutEntry>? = null

    /** Reads the apps again after [changed] ones did. Only their icons are drawn anew: the others' are still right, and search opens with all of them. */
    private fun refresh(vararg changed: String) {
        shortcutCache = null
        peopleCache = null
        scope.launch {
            icons.snapshot().keys.filter { isPictureOf(it, changed) }.forEach(icons::remove)
            synchronized(noSigns) { noSigns.removeAll { isPictureOf(it, changed) } }
            val apps = load()
            players = loadPlayers(apps)
            _apps.value = apps
        }
    }

    private fun load(): List<AppEntry> = userManager.userProfiles.flatMap { user ->
        launcherApps.getActivityList(null, user).mapNotNull { it.toEntry() }
    }.ifEmpty { Simulator.apps(context) }.filter { it.pkg != context.packageName }
        .sortedWith { a, b -> collator.compare(a.label, b.label) }

    private fun LauncherActivityInfo.toEntry(): AppEntry? = runCatching {
        AppEntry(componentName.packageName, label.toString(), componentName, user, firstInstallTime)
    }.getOrNull()

    fun find(pkg: String): AppEntry? = _apps.value.firstOrNull { it.pkg == pkg }

    /** Badged icon (work-profile badge included), cached. Call off the main thread. */
    suspend fun icon(app: AppEntry, sizePx: Int): Bitmap? {
        val key = "${app.key}@$sizePx"
        icons.get(key)?.let { return it } // no thread hop for one already drawn
        return withContext(Dispatchers.IO) {
            runCatching {
                val info = launcherApps.resolveActivity(Intent().setComponent(app.component), app.user)
                (Simulator.icon(context, app) ?: info.getBadgedIcon(0)).toBitmap(sizePx, sizePx)
            }.getOrNull()?.also { icons.put(key, it) }
        }
    }

    /**
     * The app's sign: its icon's mark as white with alpha, [sizePx] square, trimmed and centred.
     * Null when the icon has no clean sign. Cached with the icons, including the null answer.
     */
    suspend fun sign(app: AppEntry, sizePx: Int): Bitmap? {
        if (app.key in noSigns) return null
        val key = "sign:${app.key}@$sizePx"
        icons.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val sign = runCatching {
                val info = launcherApps.resolveActivity(Intent().setComponent(app.component), app.user)
                val drawable = Simulator.icon(context, app) ?: info.getIcon(context.resources.displayMetrics.densityDpi)
                SignMaker.sign(drawable, sizePx)
            }.getOrNull()
            if (sign != null) icons.put(key, sign) else noSigns.add(app.key)
            sign
        }
    }

    /** Whether Augur may read shortcuts: only the default home app can. */
    fun canReadShortcuts(): Boolean = runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)

    /**
     * Dynamic, manifest and pinned shortcuts of every app, cached until an app or its shortcuts
     * change. Empty unless Augur is the default home.
     */
    suspend fun shortcuts(): List<ShortcutEntry> = shortcutCache ?: loadShortcuts().also { if (it.isNotEmpty()) shortcutCache = it }

    /** What [app] offers to do from outside, in its own order: its shortcuts without the people in them. */
    suspend fun actionsOf(app: AppEntry): List<ShortcutEntry> =
        shortcuts().filter { it.pkg == app.pkg && it.user == app.user && !it.info.isPinnedOnly }.sortedWith(compareBy({ !it.info.isDeclaredInManifest }, { it.info.rank }))

    /** Kept only because it was pinned somewhere: the app itself no longer offers it. */
    private val ShortcutInfo.isPinnedOnly get() = isPinned && !isDynamic && !isDeclaredInManifest

    private suspend fun loadShortcuts(): List<ShortcutEntry> = withContext(Dispatchers.IO) {
        if (!canReadShortcuts()) return@withContext emptyList()
        val labels = _apps.value.associate { it.pkg to it.label }
        val query = LauncherApps.ShortcutQuery().setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
        )
        userManager.userProfiles.flatMap { user ->
            runCatching { launcherApps.getShortcuts(query, user).orEmpty() }.getOrDefault(emptyList())
        }.filter { it.isEnabled && it.`package` != context.packageName }.map { s ->
            ShortcutEntry(
                pkg = s.`package`,
                id = s.id,
                label = (s.shortLabel ?: s.longLabel ?: s.id).toString(),
                appLabel = labels[s.`package`] ?: s.`package`,
                user = s.userHandle,
                info = s,
            )
        }
    }

    /**
     * People (step 5 idea 3): the conversation shortcuts apps cache for the people who message you
     * (`FLAG_MATCH_CACHED`), with a stable id per person per app. Only the default home can read them.
     */
    suspend fun people(): List<ShortcutEntry> = peopleCache ?: withContext(Dispatchers.IO) {
        if (!canReadShortcuts()) return@withContext emptyList()
        val labels = _apps.value.associate { it.pkg to it.label }
        val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED)
        userManager.userProfiles.flatMap { user ->
            runCatching { launcherApps.getShortcuts(query, user).orEmpty() }.getOrDefault(emptyList())
        }.filter { it.isEnabled && it.`package` != context.packageName && it.`package` in labels }.map { s ->
            ShortcutEntry(s.`package`, s.id, (s.shortLabel ?: s.longLabel ?: s.id).toString(), labels.getValue(s.`package`), s.userHandle, s, person = true)
        }
    }.also { if (it.isNotEmpty()) peopleCache = it }

    suspend fun shortcutIcon(s: ShortcutEntry, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${s.key}@$sizePx"
        icons.get(key) ?: runCatching {
            launcherApps.getShortcutBadgedIconDrawable(s.info, context.resources.displayMetrics.densityDpi)?.toBitmap(sizePx, sizePx)
        }.getOrNull()?.also { icons.put(key, it) }
    }

    /** False for apps in the system image: Android won't uninstall those. */
    fun canUninstall(app: AppEntry): Boolean = runCatching {
        launcherApps.getApplicationInfo(app.pkg, 0, app.user).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
    }.getOrDefault(false)

    internal fun startApp(app: AppEntry, bounds: Rect?, opts: Bundle?) {
        if (!Simulator.start(context, app)) launcherApps.startMainActivity(app.component, app.user, bounds, opts)
    }

    internal fun startShortcut(s: ShortcutEntry, bounds: Rect?, opts: Bundle?) =
        launcherApps.startShortcut(s.pkg, s.id, bounds, opts, s.user)

    fun openAppInfo(app: AppEntry, bounds: Rect?) =
        launcherApps.startAppDetailsActivity(app.component, app.user, bounds, null)

    private companion object { const val UPDATE_WINDOW_MS = 60_000L }
}

/** Whether [key], under which a picture is kept (an app's icon or sign, a shortcut's icon), belongs to one of [pkgs]. */
internal fun isPictureOf(key: String, pkgs: Array<out String>): Boolean = key.removePrefix("sign:").substringBefore('/') in pkgs
