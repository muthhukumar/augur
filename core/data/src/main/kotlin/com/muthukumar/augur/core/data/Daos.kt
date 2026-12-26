package com.muthukumar.augur.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LogDao {
    @Insert suspend fun insertEvents(events: List<UsageEvent>)
    @Insert suspend fun insertEvent(event: UsageEvent): Long
    @Insert suspend fun insertLaunch(launch: Launch): Long
    @Insert suspend fun insertScreenOn(screenOn: ScreenOn): Long
    @Insert suspend fun insertContext(snapshot: ContextSnapshot): Long
    @Insert suspend fun insertPackageEvent(event: PackageEvent)

    /** Gives the place to the context samples since [fromTs] that were taken before it was known. */
    @Query("UPDATE ContextSnapshot SET placeId = :placeId WHERE placeId IS NULL AND ts >= :fromTs")
    suspend fun fillPlace(placeId: Long, fromTs: Long): Int
    @Insert suspend fun insertFeedback(feedback: Feedback): Long
    @Insert suspend fun insertTileUse(use: TileUse): Long

    /** Tile uses after [afterId], in time order (TileRanker loads them incrementally). */
    @Query("SELECT * FROM TileUse WHERE id > :afterId ORDER BY ts, id")
    suspend fun tileUsesAfter(afterId: Long): List<TileUse>

    @Query("SELECT COUNT(*) FROM TileUse") suspend fun tileUseCount(): Int

    @Insert suspend fun insertMusicPlay(play: MusicPlay): Long
    /** It is still playing, or stopped at [until]. */
    @Query("UPDATE MusicPlay SET untilTs = :until WHERE id = :id") suspend fun musicPlayedUntil(id: Long, until: Long)
    @Query("SELECT m.pkg AS pkg, m.ts AS ts, m.untilTs AS untilTs, c.placeId AS placeId FROM MusicPlay m LEFT JOIN ContextSnapshot c ON c.id = m.contextId WHERE m.untilTs >= :fromTs ORDER BY m.ts")
    suspend fun musicSince(fromTs: Long): List<MusicPlayed>
    @Query("SELECT pkg FROM MusicPlay ORDER BY ts DESC LIMIT 1") suspend fun lastMusicApp(): String?

    /** Launches after [afterId] (TileRanker's incremental update), minus non-launch packages. */
    @Query("SELECT * FROM Launch WHERE id > :afterId AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchesAfter(afterId: Long): List<Launch>
    @Insert suspend fun insertNotification(event: NotificationEvent): Long

    /** The only in-place write to a raw table: fills `unlockTs` once, when it is still null. */
    @Query("UPDATE ScreenOn SET unlockTs = :ts WHERE id = :id AND unlockTs IS NULL")
    suspend fun setUnlockTs(id: Long, ts: Long)

    /** Newest system event already stored (Augur's own markers excluded); null on an empty log. */
    @Query("SELECT MAX(ts) FROM UsageEvent WHERE type < ${UsageEventType.FIRST_MARKER}")
    suspend fun maxEventTs(): Long?

    /** The newest stored event as it changes: home reads the system's log a moment after he comes back to it. */
    @Query("SELECT MAX(ts) FROM UsageEvent")
    fun newestEvent(): Flow<Long?>

    /** When the screen went off and when the phone was unlocked, since [from]. */
    @Query("SELECT ts, type FROM UsageEvent WHERE type IN (${UsageEventType.SCREEN_NON_INTERACTIVE}, ${UsageEventType.KEYGUARD_HIDDEN}) AND ts >= :from ORDER BY ts, id")
    suspend fun locks(from: Long): List<LockEvent>

    @Query("SELECT * FROM ScreenOn ORDER BY id DESC LIMIT 1")
    suspend fun latestScreenOn(): ScreenOn?

    /** Last screen on/off event of a session, to tell whether it is still open. */
    @Query(
        "SELECT type FROM UsageEvent WHERE sessionId = :sessionId AND type IN " +
            "(${UsageEventType.SCREEN_INTERACTIVE}, ${UsageEventType.SCREEN_NON_INTERACTIVE}) " +
            "ORDER BY ts DESC, id DESC LIMIT 1",
    )
    suspend fun lastScreenEventType(sessionId: Long): Int?

    /** Last package resumed in a session (any package, including home). */
    @Query(
        "SELECT pkg FROM UsageEvent WHERE sessionId = :sessionId AND type = ${UsageEventType.ACTIVITY_RESUMED} " +
            "AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) " +
            "ORDER BY ts DESC, id DESC LIMIT 1",
    )
    suspend fun lastResumedPkg(sessionId: Long): String?

    /** Fills `homeShownTs` once, the first time home is shown in a screen session. */
    @Query("UPDATE ScreenOn SET homeShownTs = :ts WHERE id = :id AND homeShownTs IS NULL")
    suspend fun setHomeShownTs(id: Long, ts: Long)

    /** Launches Augur performed that ingestion hasn't counted yet. */
    @Query("SELECT * FROM Launch WHERE homeOriginated = 1 AND id > :afterId ORDER BY ts, id")
    suspend fun homeLaunchesAfter(afterId: Long): List<Launch>

    /** Home launches of [pkg] in `[fromTs, toTs]` that an earlier run already counted (id <= [maxId]). */
    @Query(
        "SELECT COUNT(*) FROM Launch WHERE homeOriginated = 1 AND pkg = :pkg AND id <= :maxId " +
            "AND ts BETWEEN :fromTs AND :toTs",
    )
    suspend fun countedHomeLaunches(pkg: String, fromTs: Long, toTs: Long, maxId: Long): Int

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.NOTIFICATION_CLICK} AND ts BETWEEN :fromTs AND :toTs ORDER BY ts")
    suspend fun notificationClicks(fromTs: Long, toTs: Long): List<UsageEvent>

    @Query("SELECT * FROM ScreenOn WHERE id = :id")
    suspend fun screenOn(id: Long): ScreenOn?

    @Query("SELECT * FROM ContextSnapshot WHERE id = :id")
    suspend fun context(id: Long): ContextSnapshot?

    /**
     * The live sample nearest to [ts]: a snapshot the sampler took, not one built for a screen
     * session (those are referenced by a `ScreenOn`).
     */
    @Query(
        "SELECT * FROM ContextSnapshot WHERE ABS(ts - :ts) <= :withinMs " +
            "AND id NOT IN (SELECT contextId FROM ScreenOn) ORDER BY ABS(ts - :ts), id LIMIT 1",
    )
    suspend fun nearestContext(ts: Long, withinMs: Long): ContextSnapshot?

    /** Every launch, minus those of [NonLaunchPackage]s: what counts and replay read. */
    @Query("SELECT * FROM Launch WHERE pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun allLaunches(): List<Launch>

    /** The newest launch of every app, a [NonLaunchPackage] left out. */
    @Query("SELECT pkg, MAX(ts) AS ts FROM Launch WHERE pkg NOT IN (SELECT pkg FROM NonLaunchPackage) GROUP BY pkg")
    suspend fun lastOpens(): List<LastOpen>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertNonLaunch(p: NonLaunchPackage)

    @Query("SELECT COUNT(*) FROM NonLaunchPackage") suspend fun nonLaunchCount(): Int

    @Query("SELECT DISTINCT pkg FROM Launch WHERE homeOriginated = 0") suspend fun otherLaunchPackages(): List<String>

    @Query("SELECT * FROM ScreenOn")
    suspend fun allScreenOns(): List<ScreenOn>

    @Query("SELECT * FROM ContextSnapshot")
    suspend fun allContexts(): List<ContextSnapshot>

    /** Replay input: every screen session's context. */
    @Query(
        "SELECT s.id AS screenOnId, c.placeId AS placeId, c.motion AS motion, c.headphones AS headphones, " +
            "c.charging AS charging FROM ScreenOn s JOIN ContextSnapshot c ON c.id = s.contextId",
    )
    suspend fun sessionContexts(): List<SessionContext>

    @Query("SELECT * FROM Feedback WHERE ts >= :fromTs ORDER BY ts")
    suspend fun feedbackSince(fromTs: Long): List<Feedback>

    /** The previous launch in a screen session (L1's prev for a ranking made now). */
    @Query("SELECT pkg FROM Launch WHERE screenOnId = :screenOnId AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts DESC, id DESC LIMIT 1")
    suspend fun lastLaunchPkg(screenOnId: Long): String?

    /** Spec: shortcuts you've launched through Augur [min] or more times are candidates. */
    @Query(
        "SELECT pkg, shortcutId FROM Launch WHERE homeOriginated = 1 AND shortcutId IS NOT NULL " +
            "GROUP BY pkg, shortcutId HAVING COUNT(*) >= :min",
    )
    suspend fun frequentShortcuts(min: Int): List<ShortcutKey>

    /** Widget feedback in time order, with the context of the screen session it happened in. */
    @Query(
        "SELECT f.ts AS ts, f.kind AS kind, f.widgetId AS widgetId, c.placeId AS placeId, c.motion AS motion, " +
            "c.headphones AS headphones, c.charging AS charging FROM Feedback f " +
            "LEFT JOIN ContextSnapshot c ON c.id = f.contextId WHERE f.widgetId IS NOT NULL ORDER BY f.ts, f.id",
    )
    suspend fun widgetFeedback(): List<WidgetFeedback>

    @Query("SELECT COUNT(*) FROM Feedback") suspend fun feedbackCount(): Int

    /** When every app was launched since [fromTs], for the rhythm wallpaper. */
    @Query("SELECT ts FROM Launch WHERE ts >= :fromTs AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchTimesSince(fromTs: Long): List<Long>

    /** Opens per package in `[fromTs, toTs)`, minus non-launch packages; one query for every limit. */
    @Query(
        "SELECT pkg, COUNT(*) AS opens FROM Launch WHERE ts >= :fromTs AND ts < :toTs " +
            "AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) GROUP BY pkg",
    )
    fun dailyOpens(fromTs: Long, toTs: Long): Flow<List<PkgOpens>>

    /** Launch times of [pkg] in `[fromTs, toTs)`, in time order; non-launch packages left out. */
    @Query(
        "SELECT ts FROM Launch WHERE pkg = :pkg AND ts >= :fromTs AND ts < :toTs " +
            "AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id",
    )
    suspend fun launchTimesOf(pkg: String, fromTs: Long, toTs: Long): List<Long>

    /** Earliest launch in the log, minus non-launch packages; null on an empty log. */
    @Query("SELECT MIN(ts) FROM Launch WHERE pkg NOT IN (SELECT pkg FROM NonLaunchPackage)")
    suspend fun firstLaunchTs(): Long?

    @Query("SELECT COUNT(*) FROM NotificationEvent") suspend fun notificationCount(): Int
    @Query("SELECT COUNT(*) FROM NotificationEvent WHERE isConversation = 1 AND senderKey IS NOT NULL") suspend fun messageCount(): Int

    /** Apps added since [fromTs], newest first: home says a new one is there until it is opened. */
    @Query(
        "SELECT pkg, MAX(ts) AS ts FROM PackageEvent WHERE `change` = 'ADDED' AND ts >= :fromTs AND pkg NOT IN (SELECT pkg FROM Launch) " +
            "GROUP BY pkg ORDER BY ts DESC",
    )
    fun newApps(fromTs: Long): Flow<List<PackageTs>>

    /** Apps updated since [fromTs] and not opened since, newest first. */
    @Query(
        "SELECT pkg, MAX(ts) AS ts FROM PackageEvent WHERE `change` = 'UPDATED' AND ts >= :fromTs " +
            "AND NOT EXISTS (SELECT 1 FROM Launch WHERE Launch.pkg = PackageEvent.pkg AND Launch.ts >= PackageEvent.ts) GROUP BY pkg ORDER BY ts DESC",
    )
    fun updatedApps(fromTs: Long): Flow<List<PackageTs>>

    /** Home launches since [fromTs], each with how many apps the row showed then. */
    @Query(
        "SELECT l.ts AS ts, l.source AS source, l.slot AS slot, s.rowSize AS rowSize FROM Launch l LEFT JOIN ScreenOn s ON s.id = l.screenOnId " +
            "WHERE l.homeOriginated = 1 AND l.ts >= :fromTs ORDER BY l.ts",
    )
    suspend fun homeLaunchesSince(fromTs: Long): List<HomeLaunch>

    /** The newest launch through Augur of each shortcut since [fromTs] (people not used lately are hidden). */
    @Query("SELECT pkg, shortcutId, MAX(ts) AS ts FROM Launch WHERE shortcutId IS NOT NULL AND ts >= :fromTs GROUP BY pkg, shortcutId")
    suspend fun latestShortcutLaunches(fromTs: Long): List<ShortcutTs>

    /** The newest notification per sender hash since [fromTs] (the People line's order after p). */
    @Query("SELECT senderKey AS sender, MAX(ts) AS ts FROM NotificationEvent WHERE senderKey IS NOT NULL AND ts >= :fromTs GROUP BY senderKey")
    suspend fun latestBySender(fromTs: Long): List<SenderTs>

    @Query("SELECT COUNT(*) FROM UsageEvent")
    suspend fun eventCount(): Int

    @Query("SELECT COUNT(*) FROM Launch")
    suspend fun launchCount(): Int

    // ---- the log page

    @Query(
        "SELECT l.id AS launchId, l.ts AS ts, l.pkg AS pkg, l.source AS source, l.screenOnId AS screenOnId, " +
            "c.placeId AS placeId, c.motion AS motion, c.headphones AS headphones, c.charging AS charging, " +
            "c.hourOfWeek AS screenOnHourOfWeek, c.ts AS contextTs, " +
            "(SELECT p.pkg FROM Launch p WHERE p.screenOnId = l.screenOnId AND (p.ts < l.ts OR (p.ts = l.ts AND p.id < l.id)) " +
            "  AND p.pkg NOT IN (SELECT pkg FROM NonLaunchPackage) " +
            "  ORDER BY p.ts DESC, p.id DESC LIMIT 1) AS prevPkg " +
            "FROM Launch l JOIN ScreenOn s ON s.id = l.screenOnId JOIN ContextSnapshot c ON c.id = s.contextId " +
            "WHERE l.ts >= :fromTs AND l.pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY l.ts DESC, l.id DESC",
    )
    fun launchesSince(fromTs: Long): Flow<List<LaunchWithContext>>

    @Query("SELECT * FROM UsageEvent WHERE ts >= :fromTs ORDER BY ts DESC, id DESC")
    fun eventsSince(fromTs: Long): Flow<List<UsageEvent>>

    /** Resumed, paused and screen-off events in `[fromTs, toTs]`, oldest first, for the stays in front. */
    @Query(
        "SELECT * FROM UsageEvent WHERE ts BETWEEN :fromTs AND :toTs AND type IN " +
            "(${UsageEventType.ACTIVITY_RESUMED}, ${UsageEventType.ACTIVITY_PAUSED}, ${UsageEventType.SCREEN_NON_INTERACTIVE}) " +
            "ORDER BY ts, id",
    )
    suspend fun eventsBetween(fromTs: Long, toTs: Long): List<UsageEvent>

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.GAP} ORDER BY ts DESC")
    fun gaps(): Flow<List<UsageEvent>>

    /** First system event after [ts]: where a gap that started at [ts] ended. */
    @Query("SELECT MIN(ts) FROM UsageEvent WHERE ts > :ts AND type < ${UsageEventType.FIRST_MARKER}")
    suspend fun firstEventAfter(ts: Long): Long?

    /** True when the screen came on in `[fromTs, toTs]`. */
    @Query("SELECT EXISTS(SELECT 1 FROM UsageEvent WHERE type = ${UsageEventType.SCREEN_INTERACTIVE} AND ts BETWEEN :fromTs AND :toTs)")
    suspend fun screenOnBetween(fromTs: Long, toTs: Long): Boolean

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.GAP} ORDER BY ts")
    suspend fun gapList(): List<UsageEvent>
}

data class ShortcutKey(val pkg: String, val shortcutId: String)
data class PackageTs(val pkg: String, val ts: Long)
data class LastOpen(val pkg: String, val ts: Long)
data class PkgOpens(val pkg: String, val opens: Int)
data class MusicPlayed(val pkg: String, val ts: Long, val untilTs: Long, val placeId: Long?)
data class HomeLaunch(val ts: Long, val source: LaunchSource, val slot: Int?, val rowSize: Int?)

data class SenderTs(val sender: String, val ts: Long)
data class ShortcutTs(val pkg: String, val shortcutId: String, val ts: Long) {
    val key: String get() = "$pkg/$shortcutId"
}

data class WidgetFeedback(
    val ts: Long,
    val kind: FeedbackKind,
    val widgetId: Int,
    val placeId: Long?,
    val motion: Motion?,
    val headphones: Boolean?,
    val charging: Boolean?,
)

data class SessionContext(
    val screenOnId: Long,
    val placeId: Long?,
    val motion: Motion,
    val headphones: Boolean,
    val charging: Boolean,
)

data class LaunchWithContext(
    val launchId: Long,
    val ts: Long,
    val pkg: String,
    val source: LaunchSource,
    val screenOnId: Long,
    val placeId: Long?,
    val motion: Motion,
    val headphones: Boolean,
    val charging: Boolean,
    val screenOnHourOfWeek: Int,
    val contextTs: Long,
    val prevPkg: String?,
)

@Dao
interface SeedDao {
    @Query("SELECT * FROM UsageSeed ORDER BY pkg") suspend fun all(): List<UsageSeed>
    @Query("DELETE FROM UsageSeed") suspend fun clear()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(rows: List<UsageSeed>)
}

@Dao
interface PlaceDao {
    @Insert suspend fun insertObservation(observation: PlaceObservation): Long
    @Query("SELECT * FROM PlaceObservation ORDER BY ts, id") suspend fun allObservations(): List<PlaceObservation>
    @Query("SELECT * FROM Place ORDER BY id") suspend fun allPlaces(): List<Place>
    @Query("SELECT * FROM Place ORDER BY id") fun places(): Flow<List<Place>>
    @Insert suspend fun insertPlace(place: Place): Long
    @Update suspend fun updatePlace(place: Place)
}

@Dao
interface HomeDao {
    @Query("SELECT * FROM AppMeta") fun appMeta(): Flow<List<AppMeta>>
    @Query("SELECT * FROM AppMeta") suspend fun appMetaList(): List<AppMeta>
    @Query("SELECT * FROM AppMeta WHERE pkg = :pkg") suspend fun appMeta(pkg: String): AppMeta?
    @Upsert suspend fun upsertAppMeta(meta: AppMeta)
    @Upsert suspend fun upsertAppMeta(meta: List<AppMeta>)

    @Query("SELECT * FROM WidgetSlot ORDER BY `order`") fun widgets(): Flow<List<WidgetSlot>>
    @Query("SELECT * FROM WidgetSlot ORDER BY `order`") suspend fun widgetList(): List<WidgetSlot>
    @Upsert suspend fun upsertWidget(slot: WidgetSlot)
    @Upsert suspend fun upsertWidgets(slots: List<WidgetSlot>)
    @Query("DELETE FROM WidgetSlot WHERE appWidgetId = :id") suspend fun deleteWidget(id: Int)
    @Query("UPDATE WidgetSlot SET pinnedUntil = :until WHERE appWidgetId = :id") suspend fun pinWidget(id: Int, until: Long?)
}

@Dao
interface EvalDao {
    @Insert suspend fun insertResults(rows: List<ReplayResult>)

    @Query("SELECT * FROM ReplayResult WHERE runTs = (SELECT MAX(runTs) FROM ReplayResult) ORDER BY id")
    fun latestRun(): Flow<List<ReplayResult>>
}

/** The trained rankers. */
@Dao
interface LearnDao {
    @Insert suspend fun insertModel(m: LinearModelRow): Long
    @Query("SELECT * FROM LinearModel ORDER BY version DESC LIMIT 1") suspend fun latestModel(): LinearModelRow?
    @Query("SELECT version, trainedTs, replayTop4, examples FROM LinearModel ORDER BY version DESC LIMIT 1") fun latestModelInfo(): Flow<ModelInfo?>
    @Query("SELECT MAX(version) FROM LinearModel") suspend fun latestModelVersion(): Long?
    @Query("UPDATE LinearModel SET replayTop4 = :top4 WHERE version = :version") suspend fun setReplayTop4(version: Long, top4: Double?)
}

/**
 * Settings → Data: event-log retention and "Erase all learning". Retention prunes the raw log by
 * time; erase empties everything learned from it.
 */
@Dao
interface MaintenanceDao {
    @Query("DELETE FROM UsageEvent WHERE ts < :before") suspend fun pruneEvents(before: Long): Int
    @Query("DELETE FROM Launch WHERE ts < :before") suspend fun pruneLaunches(before: Long): Int
    @Query("DELETE FROM Shown WHERE screenOnId IN (SELECT id FROM ScreenOn WHERE ts < :before)") suspend fun pruneShown(before: Long): Int
    @Query("DELETE FROM PackageEvent WHERE ts < :before") suspend fun prunePackageEvents(before: Long): Int
    @Query("DELETE FROM ScreenOn WHERE ts < :before") suspend fun pruneScreenOns(before: Long): Int
    @Query("DELETE FROM Feedback WHERE ts < :before") suspend fun pruneFeedback(before: Long): Int
    @Query("DELETE FROM ContextSnapshot WHERE ts < :before") suspend fun pruneContexts(before: Long): Int
    @Query("DELETE FROM NotificationEvent WHERE ts < :before") suspend fun pruneNotifications(before: Long): Int
    @Query("DELETE FROM PlaceObservation WHERE ts < :before") suspend fun pruneObservations(before: Long): Int
    @Query("DELETE FROM TileUse WHERE ts < :before") suspend fun pruneTileUses(before: Long): Int
    @Query("DELETE FROM MusicPlay WHERE ts < :before") suspend fun pruneMusic(before: Long): Int

    @Query("SELECT MIN(ts) FROM UsageEvent") suspend fun firstEventTs(): Long?

    @Query("DELETE FROM UsageEvent") suspend fun clearEvents()
    @Query("DELETE FROM Launch") suspend fun clearLaunches()
    @Query("DELETE FROM ScreenOn") suspend fun clearScreenOns()
    @Query("DELETE FROM ContextSnapshot") suspend fun clearContexts()
    @Query("DELETE FROM Shown") suspend fun clearShown()
    @Query("DELETE FROM PackageEvent") suspend fun clearPackageEvents()
    @Query("DELETE FROM Feedback") suspend fun clearFeedback()
    @Query("DELETE FROM NotificationEvent") suspend fun clearNotifications()
    @Query("DELETE FROM PlaceObservation") suspend fun clearObservations()
    @Query("DELETE FROM TileUse") suspend fun clearTileUses()
    @Query("DELETE FROM MusicPlay") suspend fun clearMusic()
    @Query("DELETE FROM Place") suspend fun clearPlaces()
    @Query("DELETE FROM UsageSeed") suspend fun clearSeeds()
    @Query("DELETE FROM ReplayResult") suspend fun clearReplays()
    @Query("DELETE FROM LinearModel") suspend fun clearModels()
    /** "Never here" points at places, which are erased with everything else. */
    @Query("UPDATE AppMeta SET excludedPlaces = ''") suspend fun clearExcludedPlaces()
}

data class ModelInfo(val version: Long, val trainedTs: Long, val replayTop4: Double?, val examples: Int)
