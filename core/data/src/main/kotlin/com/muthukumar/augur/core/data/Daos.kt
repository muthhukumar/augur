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

    /** The confirmed mode of the latest context sample, or null (the rhythm wallpaper's tint). */
    @Query("SELECT modeId FROM ContextSnapshot ORDER BY ts DESC, id DESC LIMIT 1")
    suspend fun latestModeId(): Long?

    /** Every launch, minus those of [NonLaunchPackage]s: what counts and replay read. */
    @Query("SELECT * FROM Launch WHERE pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun allLaunches(): List<Launch>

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

    /** How often each key was opened from each row slot since [fromTs] (slots that keep their place). */
    @Query(
        "SELECT pkg, shortcutId, slot, COUNT(*) AS n FROM Launch WHERE source = 'PREDICTION_ROW' AND slot BETWEEN 1 AND :maxSlot " +
            "AND ts >= :fromTs GROUP BY pkg, shortcutId, slot",
    )
    suspend fun slotCounts(fromTs: Long, maxSlot: Int): List<SlotCount>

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

    @Query("SELECT COUNT(*) FROM NotificationEvent") suspend fun notificationCount(): Int
    @Query("SELECT COUNT(*) FROM NotificationEvent WHERE isConversation = 1 AND senderKey IS NOT NULL") suspend fun messageCount(): Int

    // ---- launcher step 5

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertClip(c: ClipSeen): Long

    /** The app of every launch from the clipboard chip. */
    @Query("SELECT pkg FROM Launch WHERE source = 'CLIP'") suspend fun clipLaunches(): List<String>

    /** Row slots of home launches from the row since [fromTs], for the bounce rate per slot. */
    @Query("SELECT slot FROM Launch WHERE homeOriginated = 1 AND source = 'PREDICTION_ROW' AND slot IS NOT NULL AND ts >= :fromTs AND ts < :toTs")
    suspend fun rowLaunchSlots(fromTs: Long, toTs: Long): List<Int>

    @Query("SELECT slot FROM Feedback WHERE kind = 'BOUNCE' AND slot IS NOT NULL AND ts >= :fromTs AND ts < :toTs")
    suspend fun bounceSlots(fromTs: Long, toTs: Long): List<Int>

    @Query("SELECT COUNT(*) FROM Feedback WHERE kind = :kind AND ts >= :fromTs AND ts < :toTs") suspend fun feedbackCount(kind: FeedbackKind, fromTs: Long, toTs: Long): Int

    /** Launch counts per shortcut key launched through Augur at least [min] times (people candidates). */
    @Query("SELECT pkg, shortcutId FROM Launch WHERE homeOriginated = 1 AND shortcutId IS NOT NULL AND pkg = :pkg GROUP BY shortcutId HAVING COUNT(*) >= :min")
    suspend fun launchedShortcuts(pkg: String, min: Int): List<ShortcutKey>

    /** The newest launch through Augur of each shortcut since [fromTs] (people not used lately are hidden). */
    @Query("SELECT pkg, shortcutId, MAX(ts) AS ts FROM Launch WHERE shortcutId IS NOT NULL AND ts >= :fromTs GROUP BY pkg, shortcutId")
    suspend fun latestShortcutLaunches(fromTs: Long): List<ShortcutTs>

    /** The newest notification per sender hash since [fromTs] (the People line's order after p). */
    @Query("SELECT senderKey AS sender, MAX(ts) AS ts FROM NotificationEvent WHERE senderKey IS NOT NULL AND ts >= :fromTs GROUP BY senderKey")
    suspend fun latestBySender(fromTs: Long): List<SenderTs>

    /** Screen sessions since [fromTs] with their context, for ModeDetector. */
    @Query(
        "SELECT s.id AS screenOnId, s.ts AS ts, c.hourOfWeek AS hourOfWeek, c.placeId AS placeId, c.motion AS motion " +
            "FROM ScreenOn s JOIN ContextSnapshot c ON c.id = s.contextId WHERE s.ts >= :fromTs ORDER BY s.ts",
    )
    suspend fun sessionsSince(fromTs: Long): List<SessionRow>

    @Query("SELECT screenOnId, pkg, shortcutId FROM Launch WHERE ts >= :fromTs AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchKeysSince(fromTs: Long): List<ShownKey>

    @Query("SELECT COUNT(*) FROM UsageEvent")
    suspend fun eventCount(): Int

    @Query("SELECT COUNT(*) FROM Launch")
    suspend fun launchCount(): Int

    // ---- debug screen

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

    // ------------------------------------------------------------ M6 live metrics

    /** Launches in `[fromTs, toTs)`, minus non-launch packages. */
    @Query("SELECT * FROM Launch WHERE ts >= :fromTs AND ts < :toTs AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchesBetween(fromTs: Long, toTs: Long): List<Launch>

    @Query("SELECT * FROM ScreenOn WHERE ts >= :fromTs AND ts < :toTs ORDER BY ts, id")
    suspend fun screenOnsBetween(fromTs: Long, toTs: Long): List<ScreenOn>

    @Query("SELECT sessionId, ts, pkg FROM UsageEvent WHERE type = ${UsageEventType.ACTIVITY_RESUMED} AND ts >= :fromTs AND ts < :toTs ORDER BY ts, id")
    suspend fun resumesBetween(fromTs: Long, toTs: Long): List<ResumeRow>

    @Query("SELECT * FROM Feedback WHERE kind IN ('NOT_NOW', 'NEVER_HERE') AND ts >= :fromTs AND ts < :toTs ORDER BY ts")
    suspend fun correctionsBetween(fromTs: Long, toTs: Long): List<Feedback>
}

data class ShortcutKey(val pkg: String, val shortcutId: String)
data class SlotCount(val pkg: String, val shortcutId: String?, val slot: Int, val n: Int) {
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"
}

data class SenderTs(val sender: String, val ts: Long)
data class ShortcutTs(val pkg: String, val shortcutId: String, val ts: Long) {
    val key: String get() = "$pkg/$shortcutId"
}

data class ResumeRow(val sessionId: Long, val ts: Long, val pkg: String)

/** A launched key in a screen session. */
data class ShownKey(val screenOnId: Long, val pkg: String, val shortcutId: String?) {
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"
}

data class SessionRow(val screenOnId: Long, val ts: Long, val hourOfWeek: Int, val placeId: Long?, val motion: Motion)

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
    @Query("UPDATE AppMeta SET pinnedSlot = NULL WHERE pinnedSlot = :slot") suspend fun clearSlot(slot: Int)
    @Query("UPDATE AppMeta SET pinnedSlot = NULL WHERE pkg = :pkg") suspend fun unpin(pkg: String)

    @Query("SELECT * FROM WidgetSlot ORDER BY `order`") fun widgets(): Flow<List<WidgetSlot>>
    @Query("SELECT * FROM WidgetSlot ORDER BY `order`") suspend fun widgetList(): List<WidgetSlot>
    @Upsert suspend fun upsertWidget(slot: WidgetSlot)
    @Upsert suspend fun upsertWidgets(slots: List<WidgetSlot>)
    @Query("DELETE FROM WidgetSlot WHERE appWidgetId = :id") suspend fun deleteWidget(id: Int)
    @Query("UPDATE WidgetSlot SET pinnedUntil = :until WHERE appWidgetId = :id") suspend fun pinWidget(id: Int, until: Long?)

    @Query("SELECT * FROM PeekWidget") fun peekWidgets(): Flow<List<PeekWidget>>
    @Upsert suspend fun upsertPeek(p: PeekWidget)
    @Query("DELETE FROM PeekWidget WHERE pkg = :pkg") suspend fun deletePeek(pkg: String)
}

@Dao
interface EvalDao {
    @Insert suspend fun insertResults(rows: List<ReplayResult>)

    @Query("SELECT * FROM ReplayResult WHERE runTs = (SELECT MAX(runTs) FROM ReplayResult) ORDER BY id")
    fun latestRun(): Flow<List<ReplayResult>>
}

/** The trained rankers, and modes. */
@Dao
interface LearnDao {
    @Insert suspend fun insertModel(m: LinearModelRow): Long
    @Query("SELECT * FROM LinearModel ORDER BY version DESC LIMIT 1") suspend fun latestModel(): LinearModelRow?
    @Query("SELECT version, trainedTs, replayTop4, examples FROM LinearModel ORDER BY version DESC LIMIT 1") fun latestModelInfo(): Flow<ModelInfo?>
    @Query("SELECT MAX(version) FROM LinearModel") suspend fun latestModelVersion(): Long?
    @Query("UPDATE LinearModel SET replayTop4 = :top4 WHERE version = :version") suspend fun setReplayTop4(version: Long, top4: Double?)

    @Query("SELECT * FROM Mode ORDER BY confirmed DESC, id") fun modes(): Flow<List<Mode>>
    @Query("SELECT * FROM Mode ORDER BY confirmed DESC, id") suspend fun modeList(): List<Mode>
    @Query("SELECT * FROM Mode WHERE id = :id") suspend fun mode(id: Long): Mode?
    @Query("SELECT * FROM Mode WHERE signature = :signature") suspend fun modeBySignature(signature: String): Mode?
    @Insert suspend fun insertMode(m: Mode): Long
    @Update suspend fun updateMode(m: Mode)
    @Query("DELETE FROM Mode WHERE id = :id") suspend fun deleteMode(id: Long)
    /** Proposals the latest detection no longer supports. Confirmed modes stay until you delete them. */
    @Query("DELETE FROM Mode WHERE confirmed = 0 AND signature NOT IN (:keep)") suspend fun deleteStaleProposals(keep: List<String>)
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
    @Query("DELETE FROM ClipSeen WHERE ts < :before") suspend fun pruneClips(before: Long): Int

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
    @Query("DELETE FROM ClipSeen") suspend fun clearClips()
    @Query("DELETE FROM Place") suspend fun clearPlaces()
    @Query("DELETE FROM UsageSeed") suspend fun clearSeeds()
    @Query("DELETE FROM ReplayResult") suspend fun clearReplays()
    @Query("DELETE FROM LinearModel") suspend fun clearModels()
    @Query("DELETE FROM Mode") suspend fun clearModes()
    /** "Never here" points at places, which are erased with everything else. */
    @Query("UPDATE AppMeta SET excludedPlaces = ''") suspend fun clearExcludedPlaces()
}

data class ModelInfo(val version: Long, val trainedTs: Long, val replayTop4: Double?, val examples: Int)
