package com.muthukumar.augur.core.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

@Database(
    version = 1,
    exportSchema = true,
    entities = [
        UsageEvent::class, Launch::class, ScreenOn::class, ContextSnapshot::class, Shown::class,
        Feedback::class, NotificationEvent::class, PlaceObservation::class,
        AppCount::class, TransitionCount::class, FeatureCount::class,
        Place::class,
    ],
)
@TypeConverters(Converters::class)
abstract class AugurDatabase : RoomDatabase() {
    abstract fun logDao(): LogDao
    abstract fun countDao(): CountDao
    abstract fun placeDao(): PlaceDao

    companion object { const val NAME = "augur.db" }
}

internal class Converters {
    // Enums are stored by name so reordering an enum never rewrites history.
    @TypeConverter fun launchSource(v: LaunchSource): String = v.name
    @TypeConverter fun launchSource(v: String): LaunchSource = LaunchSource.valueOf(v)
    @TypeConverter fun motion(v: Motion): String = v.name
    @TypeConverter fun motion(v: String): Motion = Motion.valueOf(v)
    @TypeConverter fun surface(v: ShownSurface): String = v.name
    @TypeConverter fun surface(v: String): ShownSurface = ShownSurface.valueOf(v)
    @TypeConverter fun feedback(v: FeedbackKind): String = v.name
    @TypeConverter fun feedback(v: String): FeedbackKind = FeedbackKind.valueOf(v)
    @TypeConverter fun arm(v: ExperimentArm?): String? = v?.name
    @TypeConverter fun arm(v: String?): ExperimentArm? = v?.let(ExperimentArm::valueOf)

    // BSSIDs are colon-separated hex, so a comma is a safe separator.
    @TypeConverter fun strings(v: List<String>): String = v.joinToString(",")
    @TypeConverter fun strings(v: String): List<String> = if (v.isEmpty()) emptyList() else v.split(",")
}
