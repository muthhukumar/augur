package com.muthukumar.augur.core.data

import androidx.room.Dao
import androidx.room.Insert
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
    @Insert suspend fun insertShown(rows: List<Shown>)
    @Insert suspend fun insertFeedback(feedback: Feedback): Long
    @Insert suspend fun insertNotification(event: NotificationEvent): Long

    /** The only in-place write to a raw table: fills `unlockTs` once, when it is still null. */
    @Query("UPDATE ScreenOn SET unlockTs = :ts WHERE id = :id AND unlockTs IS NULL")
    suspend fun setUnlockTs(id: Long, ts: Long)

    /** Newest system event already stored (GAP markers excluded); null on an empty log. */
    @Query("SELECT MAX(ts) FROM UsageEvent WHERE type != ${UsageEventType.GAP}")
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
            "ORDER BY ts DESC, id DESC LIMIT 1",
    )
    suspend fun lastResumedPkg(sessionId: Long): String?

    @Query("SELECT pkg FROM Launch WHERE screenOnId = :screenOnId ORDER BY ts DESC, id DESC LIMIT 1")
    suspend fun lastLaunchPkg(screenOnId: Long): String?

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

    @Query("SELECT * FROM Launch ORDER BY ts, id")
    suspend fun allLaunches(): List<Launch>

    @Query("SELECT * FROM ScreenOn")
    suspend fun allScreenOns(): List<ScreenOn>

    @Query("SELECT * FROM ContextSnapshot")
    suspend fun allContexts(): List<ContextSnapshot>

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
            "  ORDER BY p.ts DESC, p.id DESC LIMIT 1) AS prevPkg " +
            "FROM Launch l JOIN ScreenOn s ON s.id = l.screenOnId JOIN ContextSnapshot c ON c.id = s.contextId " +
            "WHERE l.ts >= :fromTs ORDER BY l.ts DESC, l.id DESC",
    )
    fun launchesSince(fromTs: Long): Flow<List<LaunchWithContext>>

    @Query("SELECT * FROM UsageEvent WHERE ts >= :fromTs ORDER BY ts DESC, id DESC")
    fun eventsSince(fromTs: Long): Flow<List<UsageEvent>>

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.GAP} ORDER BY ts DESC")
    fun gaps(): Flow<List<UsageEvent>>

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.GAP} ORDER BY ts")
    suspend fun gapList(): List<UsageEvent>
}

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
interface CountDao {
    @Query("SELECT * FROM AppCount WHERE pkg = :pkg")
    suspend fun appCount(pkg: String): AppCount?

    @Upsert suspend fun upsertAppCount(count: AppCount)

    @Query(
        "INSERT INTO TransitionCount (prevPkg, nextPkg, count) VALUES (:prev, :next, :delta) " +
            "ON CONFLICT(prevPkg, nextPkg) DO UPDATE SET count = count + :delta",
    )
    suspend fun addTransition(prev: String, next: String, delta: Double)

    @Query(
        "INSERT INTO FeatureCount (featureKey, pkg, count) VALUES (:key, :pkg, :delta) " +
            "ON CONFLICT(featureKey, pkg) DO UPDATE SET count = count + :delta",
    )
    suspend fun addFeature(key: String, pkg: String, delta: Double)

    @Query("DELETE FROM AppCount") suspend fun clearAppCounts()
    @Query("DELETE FROM TransitionCount") suspend fun clearTransitions()
    @Query("DELETE FROM FeatureCount") suspend fun clearFeatures()

    @Query("SELECT * FROM AppCount ORDER BY pkg") suspend fun allAppCounts(): List<AppCount>
    @Query("SELECT * FROM TransitionCount ORDER BY prevPkg, nextPkg") suspend fun allTransitions(): List<TransitionCount>
    @Query("SELECT * FROM FeatureCount ORDER BY featureKey, pkg") suspend fun allFeatures(): List<FeatureCount>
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
