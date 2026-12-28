package com.muthukumar.augur.feature.home

import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Back
import com.muthukumar.augur.core.context.Game
import com.muthukumar.augur.core.context.Installing
import com.muthukumar.augur.core.context.Music
import com.muthukumar.augur.core.context.Note
import com.muthukumar.augur.core.context.OverLimit
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Power
import com.muthukumar.augur.core.context.Reading
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Todo
import com.muthukumar.augur.core.context.Updated
import com.muthukumar.augur.core.context.Vocab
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

/** Something home has to say now. [id] tells one from the next, and is what swiping it away remembers. */
sealed interface Now {
    val id: Any

    /** Something just didn't work. */
    data class Said(val text: String) : Now { override val id get() = text }
    /** In the red zone: the app that went past its limit, with [left] of 100 to go. Swiped away, it stays away that day. */
    data class Over(val past: OverLimit, val left: Int, val app: AppEntry?, val day: Long) : Now { override val id get() = "over:${past.pkg}:$day" }
    data class Needs(val missing: Missing) : Now { override val id get() = missing }
    /** An app is being installed. */
    data class Arriving(val app: Installing) : Now { override val id get() = "install:${app.session}" }
    /** A task in progress: a call, the way somewhere. */
    data class Ongoing(val note: Note, val app: AppEntry?) : Now { override val id get() = note.key }
    /** Music that plays, or stopped a moment ago. */
    data class Playing(val music: Music, val app: AppEntry?) : Now { override val id get() = MUSIC }
    /** Nothing plays, but you usually listen about now. [asked]: it was told to start and hasn't yet. */
    data class Listen(val app: AppEntry, val usual: Usual, val asked: Boolean) : Now { override val id get() = MUSIC }
    /** What he was busy with before a long stay somewhere else. */
    data class Before(val back: Back) : Now { override val id get() = "before:${back.app.pkg}:${back.leftTs}" }
    /**
     * An app he usually opens about now: on [days] of the last [of] days. [scan] is the app's own way
     * to its scanner, when it offers one.
     */
    data class Habit(val app: AppEntry, val scan: ShortcutEntry?, val days: Int, val of: Int, val day: Long) : Now {
        override val id get() = "usual:${app.pkg}:$day"
    }
    /** A task for now. [says] is why it is here, [mark] what he did with it, [backs] when it could come back instead. */
    data class Do(val task: Todo, val app: AppEntry?, val star: Boolean, val says: String, val mark: Mark?, val backs: List<BackWhen>) : Now { override val id get() = "task:${task.id}" }
    /** The first look at the phone: which of today's [tasks] matters most? */
    data class Choose(val tasks: List<Todo>, val app: AppEntry?, val day: Long) : Now { override val id get() = "open:$day" }
    /** Something he saved to read, on the evening of [day]. */
    data class Read(val reading: Reading, val app: AppEntry?, val day: Long) : Now { override val id get() = "read:${reading.id}:$day" }
    /** A word from Fluency, in the morning. [told] is what he answered. */
    data class Word(val word: Vocab, val app: AppEntry?, val told: Told?, val day: Long) : Now { override val id get() = "word:${word.id}:$day" }
    /** Braine's next game, in the evening, until he has played one that day. */
    data class Play(val game: Game, val app: AppEntry?, val day: Long) : Now { override val id get() = "play:$day" }
    /** One of his apps was updated; [app] is null for Augur itself. */
    data class Fresh(val update: Updated, val app: AppEntry?) : Now { override val id get() = "updated:${update.pkg}:${update.at}" }
    /** Time to close the day: [done] tasks finished, [left] to move. [closing] is how far it has got. */
    data class Close(val app: AppEntry?, val done: Int, val left: Int, val alarm: String?, val day: Long, val closing: Closing?) : Now { override val id get() = "close:$day" }
    /** The day is closed: grey and quiet [until] his alarm, [left] from now. */
    data class Quiet(val until: String, val left: String, val untilTs: Long) : Now { override val id get() = "quiet:$untilTs" }
    /** Late in the evening: how long he would sleep from now. [from] and [alarm] are the ends of the night, as times. */
    data class Night(val alarmTs: Long, val minutes: Int, val part: Float, val from: String, val alarm: String) : Now { override val id get() = "night:$alarmTs" }
    /** When the battery runs out, or is full. */
    data class Battery(val power: Power, val until: String, val day: Long) : Now { override val id get() = "battery:${power.charging}:$day" }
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
