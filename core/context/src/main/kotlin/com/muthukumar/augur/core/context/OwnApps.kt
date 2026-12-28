package com.muthukumar.augur.core.context

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The door one of his own apps keeps for Augur: a provider that answers calls. The app names Augur's signing
 * certificate in the permission that guards it, so the phone lets nobody else in. An app that is missing, signed out
 * or too old to have a door just doesn't answer.
 */
internal class Door(private val context: Context, private val authority: String) {
    suspend fun ask(method: String, arg: String? = null, extras: Bundle? = null): Bundle? = withContext(Dispatchers.IO) {
        Simulator.door(context, authority, method, arg, extras) ?: runCatching { context.contentResolver.call(authority, method, arg, extras) }.getOrNull()
    }

    /** Starts the app in the background, without asking it anything. */
    suspend fun wake() = withContext(Dispatchers.IO) { runCatching { context.contentResolver.acquireUnstableContentProviderClient(authority)?.close() } }

    /** What [method] answers, or null when the app isn't ready to say. */
    suspend fun read(method: String, arg: String? = null): Bundle? = ask(method, arg)?.takeIf { it.getBoolean("ready") }
    /** Has the app do [method]. What it did is asked again at once. */
    suspend fun does(method: String, arg: String? = null, extras: Bundle? = null): Boolean =
        (ask(method, arg, extras)?.getBoolean("ok") == true).also { if (it) done.update { n -> n + 1 } }

    private val done = MutableStateFlow(0)

    /** The app is on the phone and has a door. */
    private fun isThere(): Boolean = runCatching { context.packageManager.resolveContentProvider(authority, 0) }.getOrNull() != null

    /**
     * What [read] makes of the app's answer to [path], asked when [visits] says he came home, unless that was a moment ago,
     * and whenever the app says that [path] changed. Asking starts the app, so it isn't done more often than it tells
     * something new; [fresh] is how long an answer holds. No answer isn't "nothing": what it said last still holds then, and it is asked again next time.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> live(path: String, visits: Flow<Long>, fresh: Long = FRESH_MS, read: (Bundle) -> T?): Flow<T?> {
        var changed = 0
        val told = callbackFlow {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { trySend(++changed) }
            }
            val watching = runCatching { context.contentResolver.registerContentObserver(Uri.parse("content://$authority/$path"), true, observer) }.isSuccess
            awaitClose { if (watching) context.contentResolver.unregisterContentObserver(observer) }
        }.onStart { emit(0) }.conflate()
        val changes = combine(told, done, ::Pair).distinctUntilChanged()
        var last: T? = null
        var asked = 0L
        var seen: Pair<Int, Int>? = null
        return combine(visits, changes, ::Pair).mapLatest { (visit, change) ->
            if (last == null || change != seen || visit - asked >= fresh) {
                val answer = ask(path)
                if (answer != null) {
                    last = if (answer.getBoolean("ready")) read(answer) else null
                    asked = visit
                    seen = change
                } else if (!isThere()) last = null
            }
            last
        }.onStart { emit(null) }.distinctUntilChanged()
    }

    private companion object {
        /** What was asked less than this before he came home still holds. */
        const val FRESH_MS = 10 * 60 * 1000L
    }
}

@Suppress("DEPRECATION") // the typed one needs a Parcelable class; a list of Bundles is what crosses here
private fun Bundle.items(key: String): List<Bundle> = getParcelableArrayList<Bundle>(key).orEmpty()

/** A task in Northstar. [minute] is the time of day it is for, [place] its project or area. */
data class Todo(val id: String, val title: String, val day: LocalDate?, val minute: Int?, val evening: Boolean, val place: String)

/** Today in Northstar: how many are [done], and what is left, in his order. [star] is the one that matters most. */
data class Tasks(val done: Int, val left: List<Todo>, val star: String?, val eveningFrom: Int)

/** His tasks, asked from Northstar. Nothing of them is kept. */
@Singleton
class Northstar @Inject constructor(@ApplicationContext private val context: Context) {
    private val door = Door(context, "$PKG.augur")

    fun today(visits: Flow<Long>): Flow<Tasks?> = door.live("today", visits) { b ->
        Tasks(b.getInt("done"), b.items("tasks").map(::todo), b.getString("star"), b.getInt("eveningFrom", EVENING))
    }

    suspend fun finish(id: String): Boolean = door.does("finish", id)
    suspend fun reopen(id: String): Boolean = door.does("reopen", id)
    /** Makes [id] the one that matters most today. */
    suspend fun star(id: String): Boolean = door.does("star", id)
    suspend fun move(ids: List<String>, day: LocalDate, evening: Boolean = false): Boolean =
        ids.isEmpty() || door.does("move", extras = Bundle().apply { putStringArray("ids", ids.toTypedArray()); putLong("day", day.toEpochDay()); if (evening) putBoolean("evening", true) })
    suspend fun wake() { door.wake() }
    suspend fun find(query: String): List<Todo>? = door.read("find", query)?.items("tasks")?.map(::todo)

    fun intent(id: String?): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("northstar://open")).setClassName(PKG, "$PKG.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .apply { if (id != null) putExtra("taskId", id) }

    private fun todo(b: Bundle) = Todo(
        b.getString("id").orEmpty(), b.getString("title").orEmpty(), b.getLong("day", Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }?.let(LocalDate::ofEpochDay),
        b.getInt("minute", -1).takeIf { it >= 0 }, b.getBoolean("evening"), b.getString("place").orEmpty(),
    )

    companion object {
        const val PKG = "com.muthukumar.northstar"
        private const val EVENING = 18 * 60
    }
}

/** Something to read in Atlas. [minutes] is what is left of it, 0 when Atlas can't say. [today]: he saved it today. */
data class Reading(val id: String, val title: String, val site: String, val minutes: Int, val progress: Float, val today: Boolean)

/** Something Atlas found: [note] is his own, the rest he saved. */
data class Kept(val id: String, val title: String, val detail: String, val kind: String, val note: Boolean)

/** What he saved to read, asked from Atlas. */
@Singleton
class Atlas @Inject constructor(@ApplicationContext private val context: Context) {
    private val door = Door(context, "$PKG.augur")

    fun tonight(visits: Flow<Long>): Flow<List<Reading>?> = door.live("tonight", visits) { b ->
        b.items("items").map { Reading(it.getString("id").orEmpty(), it.getString("title").orEmpty(), it.getString("site").orEmpty(), it.getInt("minutes"), it.getFloat("progress"), it.getBoolean("today")) }
    }

    suspend fun wake() { door.wake() }
    suspend fun find(query: String): List<Kept>? = door.read("find", query)?.items("items")
        ?.map { Kept(it.getString("id").orEmpty(), it.getString("title").orEmpty(), it.getString("detail").orEmpty(), it.getString("kind").orEmpty(), it.getBoolean("note")) }

    fun intent(id: String, note: Boolean): Intent = Intent().setClassName(PKG, "$PKG.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(if (note) "noteId" else "sourceId", id)

    companion object { const val PKG = "com.muthukumar.atlas" }
}

/** A word to learn, from Fluency. [said] is how it sounds, [today] how many he answered on home today. */
data class Vocab(val id: String, val word: String, val pos: String, val meaning: String, val example: String, val said: String, val today: Int)

/** The next word Fluency wants to ask him. */
@Singleton
class Fluency @Inject constructor(@ApplicationContext private val context: Context) {
    private val door = Door(context, "$PKG.augur")

    fun word(visits: Flow<Long>): Flow<Vocab?> = door.live("word", visits) { b ->
        fun text(key: String) = b.getString(key).orEmpty()
        Vocab(text("id"), text("word"), text("pos"), text("meaning"), text("example"), text("said"), b.getInt("today"))
    }

    /** What he answered: Fluency asks a word he knew later, and one he didn't soon. */
    suspend fun answer(id: String, knew: Boolean): Boolean = door.does(if (knew) "knew" else "again", id)

    companion object { const val PKG = "com.muthukumar.fluency" }
}

/** A game of Braine's, [line] is what it is about. [played]: he finished one today. */
data class Game(val id: String, val title: String, val line: String, val played: Boolean)

/** The game Braine has next for him. */
@Singleton
class Braine @Inject constructor(@ApplicationContext private val context: Context) {
    private val door = Door(context, "$PKG.augur")

    fun game(visits: Flow<Long>): Flow<Game?> = door.live("game", visits) {
        Game(it.getString("id").orEmpty(), it.getString("title").orEmpty(), it.getString("line").orEmpty(), it.getBoolean("played"))
    }

    /** Opens Braine in the game itself. */
    fun intent(id: String): Intent = Intent().setClassName(PKG, "$PKG.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("play", id)

    companion object { const val PKG = "com.braine.app" }
}

/** One of his apps that Parcel updated [at]. [news] says what is new, and is empty when its release doesn't. */
data class Updated(val pkg: String, val label: String, val version: String, val news: String, val at: Long)

/** What Parcel updated in the last day, newest first. */
@Singleton
class Parcel @Inject constructor(@ApplicationContext private val context: Context) {
    private val door = Door(context, "$PKG.augur")

    fun updates(visits: Flow<Long>): Flow<List<Updated>?> = door.live("updates", visits) { b ->
        b.items("items").map { Updated(it.getString("pkg").orEmpty(), it.getString("label").orEmpty(), it.getString("version").orEmpty(), it.getString("news").orEmpty(), it.getLong("at")) }
    }

    companion object { const val PKG = "com.muthukumar.parcel" }
}

/** An app that went past its daily limit: [over] minutes past [limit]. */
data class OverLimit(val pkg: String, val label: String, val over: Int, val limit: Int)

/** How much head you have [left] today, 0 to 100. In the [red] zone it is nearly used up, and [past] is the app that did it, when one did. */
data class Brain(val left: Int, val red: Boolean, val past: OverLimit?)

/** Your brain capacity, from Ascend. It sinks all day and Ascend never says so, so it is asked at every one of [brain]'s ticks. */
@Singleton
class Ascend @Inject constructor(@ApplicationContext private val context: Context) {
    private val door = Door(context, "$PKG.augur")

    fun brain(ticks: Flow<Long>): Flow<Brain?> = door.live("brain", ticks, fresh = FRESH_MS) { b ->
        val red = b.getBoolean("red")
        val past = OverLimit(b.getString("pkg").orEmpty(), b.getString("label").orEmpty(), b.getInt("over"), b.getInt("limit"))
        Brain(b.getInt("left").coerceIn(0, 100), red, past.takeIf { red && it.label.isNotEmpty() && it.over > 0 })
    }

    companion object {
        const val PKG = "com.muthukumar.ascend"
        /** Coming home just before the minute turns asks once, not twice. */
        private const val FRESH_MS = 15_000L
    }
}

/**
 * Seal is locked, so it is never asked: Augur only knows what kind of words belong there, and hands them over when he
 * wants to look. His finger opens Seal, and what is found stays in Seal.
 */
object Seal {
    const val PKG = "com.muthukumar.seal"
    private val WORDS = setOf(
        "pan", "aadhaar", "aadhar", "passport", "licence", "license", "driving", "voter", "epic", "visa", "account", "bank", "ifsc", "upi", "card", "debit", "credit", "cvv",
        "address", "pincode", "insurance", "policy", "rc", "gst", "uan", "pf", "certificate", "id",
    )

    /** Whether [query] sounds like something he keeps there. */
    fun likely(query: String): Boolean = query.lowercase().split(' ', '-', '.').any { it in WORDS }

    fun intent(query: String): Intent = Intent("com.muthukumar.seal.action.FIND").setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("query", query)
}
