package com.muthukumar.augur.core.context

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.NotificationEvent
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A task in progress that a notification stands for. */
enum class OngoingKind(val label: String) {
    NAVIGATION("Navigating"), MEDIA("Playing"), CALL("On a call"), STOPWATCH("Running"), PROGRESS("Working");

    companion object {
        fun of(category: String?, template: String?): OngoingKind? = when {
            template == Notification.MediaStyle::class.java.name || template == Notification.DecoratedMediaCustomViewStyle::class.java.name -> MEDIA
            category == Notification.CATEGORY_NAVIGATION -> NAVIGATION
            category == Notification.CATEGORY_TRANSPORT -> MEDIA
            category == Notification.CATEGORY_CALL -> CALL
            category == Notification.CATEGORY_STOPWATCH -> STOPWATCH
            category == Notification.CATEGORY_PROGRESS -> PROGRESS
            else -> null
        }
    }
}

/**
 * A notification that is on the phone now. It lives in memory while it is up, to be shown on home; its
 * words are never stored.
 */
data class Note(
    val key: String,
    val pkg: String,
    val title: String?,
    val text: String?,
    val postTs: Long,
    /** Set for a task in progress; null for something waiting for you. */
    val ongoing: OngoingKind? = null,
    /** How far that task is, 0 to 1, when its notification says so. */
    val progress: Float? = null,
    internal val intent: PendingIntent? = null,
    /** True when the notification is a conversation (a person or a group). */
    val person: Boolean = false,
    /** The first message of theirs that is still waiting; [postTs] when the notification arrived. */
    val sinceTs: Long = postTs,
    /** The conversation's picture, when its notification carries one. */
    internal val face: Icon? = null,
)

/** A new note for the same key keeps when the wait first started. */
internal fun Note.keepingSince(previous: Note?): Note = if (previous == null) this else copy(sinceTs = previous.sinceTs)

/** What the listener sees: the notifications waiting per app, and the tasks in progress. */
@Singleton
class NotificationStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AppCatalog,
    private val launcher: AppLauncher,
) {
    private val all = MutableStateFlow(Simulator.notes(context))
    private val _waiting = MutableStateFlow(waitingIn(all.value))
    /** Notifications waiting for you, by app, newest first. */
    val waiting: StateFlow<Map<String, List<Note>>> = _waiting.asStateFlow()
    private val _ongoing = MutableStateFlow(ongoingIn(all.value))
    /** The tasks in progress, newest first. A player's notification stays one while it is paused. */
    val ongoing: StateFlow<List<Note>> = _ongoing.asStateFlow()

    internal fun set(notes: List<Note>) { all.value = notes.associateBy { it.key }; publish() }
    internal fun put(note: Note) {
        val kept = note.keepingSince(all.value[note.key])
        all.update { it + (kept.key to kept) }
        publish()
    }
    internal fun remove(key: String) { all.update { it - key }; publish() }

    private fun publish() {
        _waiting.value = waitingIn(all.value)
        _ongoing.value = ongoingIn(all.value)
    }

    /**
     * Where [note] leads: its own tap, allowed to start an activity because home is in front; else its
     * app. Logged like any other launch from home.
     */
    suspend fun open(note: Note): Boolean {
        launcher.recordOnly(note.pkg, if (note.ongoing != null) LaunchSource.ONGOING else LaunchSource.NOTIFICATION)
        val sent = note.intent?.let { pi ->
            runCatching {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(context, 0, null, null, null, null, opts.toBundle())
            }.isSuccess
        } ?: false
        if (sent) return true
        val app = catalog.find(note.pkg) ?: return false
        return runCatching { catalog.startApp(app, null, null) }.isSuccess
    }

    private companion object {
        fun waitingIn(all: Map<String, Note>) = all.values.filter { it.ongoing == null }.sortedByDescending { it.postTs }.groupBy { it.pkg }
        fun ongoingIn(all: Map<String, Note>) = all.values.filter { it.ongoing != null }.sortedByDescending { it.postTs }
    }
}

/**
 * Declared in the manifest; Android binds it only after the user grants notification access.
 *
 * - What is up now goes to [NotificationStore], in memory only: the counts on home, the words on an
 *   app's hold card, the task in progress on the now line. While it is connected, [MusicPlayer] can
 *   follow the players.
 * - A notification removed with `REASON_CLICK` leaves a marker, so the app it opens is logged as a
 *   `NOTIFICATION` launch.
 * - Each new one becomes a `NotificationEvent`: the package, whether it is a conversation, and a
 *   salted SHA-256 of who it is from. Never its words.
 */
@AndroidEntryPoint
class AugurNotificationListener : NotificationListenerService() {
    @Inject lateinit var log: LogDao
    @Inject lateinit var clock: Clock
    @Inject lateinit var hasher: SenderHasher
    @Inject @AppScope lateinit var scope: CoroutineScope
    @Inject lateinit var store: NotificationStore
    @Inject lateinit var music: MusicPlayer

    override fun onListenerConnected() {
        runCatching { store.set(activeNotifications.orEmpty().mapNotNull { note(it, currentRanking) }) }
        music.start()
    }

    override fun onListenerDisconnected() {
        store.set(emptyList())
        music.stop()
    }

    /** The last `when` recorded per notification key: an update that isn't a new message is skipped. */
    private val lastWhen = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 256
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        store.remove(sbn.key)
        if (reason != REASON_CLICK) return
        val ts = clock.millis()
        val pkg = sbn.packageName
        scope.launch { log.insertEvent(UsageEvent(0, ts, pkg, null, UsageEventType.NOTIFICATION_CLICK, 0)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        val n = sbn.notification
        val note = note(sbn, rankingMap)
        if (note == null) store.remove(sbn.key) else store.put(note)
        if (sbn.packageName == packageName || sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        synchronized(lastWhen) {
            if (lastWhen[sbn.key] == n.`when`) return
            lastWhen[sbn.key] = n.`when`
        }
        val conversation = isConversation(sbn, rankingMap)
        // Who it is from: the conversation's shortcut id, else the title (a sender's name). Never the text.
        val who = n.shortcutId ?: (if (conversation) n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() else null)
        val ts = clock.millis()
        val pkg = sbn.packageName
        scope.launch {
            val sender = who?.let { hasher.hash(pkg, it) }
            log.insertNotification(NotificationEvent(0, ts, pkg, conversation, sender))
        }
    }

    /** What home shows of [sbn]; null for what it doesn't: group headers, background services, and apps whose badges are off. */
    private fun note(sbn: StatusBarNotification, rankings: RankingMap): Note? {
        val n = sbn.notification
        if (sbn.packageName == packageName) return null
        // Paused music can be swiped away, so Android no longer calls it ongoing; it isn't waiting for you either.
        val kind = OngoingKind.of(n.category, n.extras.getString(Notification.EXTRA_TEMPLATE)).takeIf { sbn.isOngoing || it == OngoingKind.MEDIA }
        if (sbn.isOngoing && kind == null) return null
        if (kind == null) {
            val ranking = Ranking()
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || rankings.getRanking(sbn.key, ranking) && !ranking.canShowBadge()) return null
        }
        val max = n.extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        return Note(
            key = sbn.key,
            pkg = sbn.packageName,
            title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            postTs = sbn.postTime,
            ongoing = kind,
            progress = if (max > 0 && !n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) n.extras.getInt(Notification.EXTRA_PROGRESS).toFloat() / max else null,
            intent = n.contentIntent,
            person = isConversation(sbn, rankings),
            face = n.getLargeIcon(),
        )
    }

    /** The listener's test for a conversation: its ranking says so, or it uses the messaging style. */
    private fun isConversation(sbn: StatusBarNotification, rankingMap: RankingMap): Boolean {
        val ranking = Ranking()
        return (rankingMap.getRanking(sbn.key, ranking) && ranking.isConversation) ||
            sbn.notification.extras.getString(Notification.EXTRA_TEMPLATE) == Notification.MessagingStyle::class.java.name
    }
}

/** Spec: anything that identifies a person is hashed with SHA-256 plus a per-install salt before writing. */
@Singleton
class SenderHasher @Inject constructor(private val settings: SettingsStore) {
    private val mutex = Mutex()
    @Volatile private var salt: ByteArray? = null

    suspend fun hash(pkg: String, who: String): String {
        val s = salt ?: mutex.withLock { salt ?: load().also { salt = it } }
        val d = MessageDigest.getInstance("SHA-256")
        d.update(s)
        d.update("$pkg\u0000$who".toByteArray())
        return Base64.encodeToString(d.digest(), Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private suspend fun load(): ByteArray {
        val stored = settings.data.first().senderSalt
        if (stored.isNotEmpty()) return Base64.decode(stored, Base64.NO_WRAP)
        val fresh = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val encoded = Base64.encodeToString(fresh, Base64.NO_WRAP)
        val kept = settings.updateData { if (it.senderSalt.isEmpty()) it.toBuilder().setSenderSalt(encoded).build() else it }.senderSalt
        return Base64.decode(kept, Base64.NO_WRAP)
    }
}
