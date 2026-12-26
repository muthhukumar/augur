package com.muthukumar.augur.feature.home

import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Installing
import com.muthukumar.augur.core.context.Music
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.engine.Usual

/** A permission Augur can't work without. */
enum class Missing(val title: String, val without: String) {
    USAGE("Usage access is off", "No suggestions until it's back on"),
    ACTIVITY("Physical activity is off", "Augur can't tell walking from driving"),
    LOCATION("Precise location is off", "Augur can't tell your places apart");

    companion object {
        fun of(p: PermissionState): Missing? = when {
            !p.usageAccess -> USAGE
            !p.activityRecognition -> ACTIVITY
            !p.preciseLocation -> LOCATION
            else -> null
        }
    }
}

/** Something the now line has to say. [id] tells one from the next, and is what swiping it away remembers. */
sealed interface Now {
    val id: Any

    /** Something just didn't work. */
    data class Said(val text: String) : Now { override val id get() = text }
    data class Needs(val missing: Missing) : Now { override val id get() = missing }
    /** An app is being installed. */
    data class Arriving(val app: Installing) : Now { override val id get() = "install:${app.session}" }
    /** A task in progress: a call, the way somewhere. */
    data class Ongoing(val note: Note, val app: AppEntry?) : Now { override val id get() = note.key }
    /** Music that plays, or stopped a moment ago. */
    data class Playing(val music: Music, val app: AppEntry?) : Now { override val id get() = MUSIC }
    /** Nothing plays, but you usually listen about now. [asked]: it was told to start and hasn't yet. */
    data class Listen(val app: AppEntry, val usual: Usual, val asked: Boolean) : Now { override val id get() = MUSIC }
    /** An app that arrived and hasn't been opened. */
    data class New(val app: AppEntry) : Now { override val id get() = "new:${app.pkg}" }
    /** Augur's log has a hole: [range] is when ("Tue 14:00–16:30"). */
    data class Gap(val ts: Long, val range: String) : Now { override val id get() = "gap:$ts" }
    data class NamePlace(val placeId: Long, val visits: Int) : Now { override val id get() = "place:$placeId" }
    /** The first week. */
    data object Settling : Now { override val id get() = "settling" }

    private companion object {
        /** One thing for as long as it's about music, so its card stays put when the music starts or stops. */
        const val MUSIC = "music"
    }
}
