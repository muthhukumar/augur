package com.muthukumar.augur.core.context

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.MusicPlay
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Where a song is: [ms] in at [at] on the clock that counts since boot, moving at [speed] (0 while it is paused). */
data class Position(val ms: Long, val at: Long, val speed: Float) {
    fun now(elapsed: Long = SystemClock.elapsedRealtime()): Long = (ms + ((elapsed - at) * speed).toLong()).coerceAtLeast(0)
    /** When the player last said so, in clock time. A player that hasn't played says boot. */
    fun saidTs(now: Long): Long = now - (SystemClock.elapsedRealtime() - at)
}

/** What a player says about itself at one moment. */
data class Playback(
    val pkg: String,
    val playing: Boolean,
    val title: String? = null,
    val artist: String? = null,
    val cover: Bitmap? = null,
    val lengthMs: Long? = null,
    val position: Position? = null,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val seeks: Boolean = false,
)

/**
 * The music on this phone: playing, or stopped at [stoppedTs]. Its words and cover are read to be shown
 * and never stored.
 */
data class Music(val playback: Playback, val startedTs: Long, val stoppedTs: Long?) {
    val pkg get() = playback.pkg
    val playing get() = stoppedTs == null
}

/**
 * What the music is after a player reported [next] (null: it is gone) at [now]. One that stops is
 * remembered with the time it stopped, also when its player closes, if [remember] says it's music:
 * a video that stops when you leave it is nothing to go back to.
 */
internal fun Music?.after(next: Playback?, now: Long, remember: (String) -> Boolean): Music? {
    val same = this?.takeIf { next == null || it.pkg == next.pkg }
    return when {
        next == null -> same?.takeIf { remember(it.pkg) }?.let { m ->
            val last = m.playback
            m.copy(
                playback = last.copy(playing = false, position = last.position?.let { Position(it.now(), it.at, 0f) }, hasPrevious = false, hasNext = false, seeks = false),
                stoppedTs = m.stoppedTs ?: now,
            )
        }
        next.playing -> Music(next, same?.takeIf { it.playing }?.startedTs ?: now, null)
        !remember(next.pkg) -> null
        same != null -> Music(next, same.startedTs, same.stoppedTs ?: now)
        else -> (next.position?.saidTs(now) ?: 0L).let { Music(next, it, it) } // paused since before Augur looked
    }
}

/**
 * Follows the phone's players and works them: Android lets an app that may read notifications do both.
 * What is played, by whom and for how long is noted (never the song), so home can offer it when you
 * usually listen.
 */
@Singleton
class MusicPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AppCatalog,
    private val log: LogDao,
    private val sampler: LiveSampler,
    private val clock: Clock,
    @AppScope private val scope: CoroutineScope,
) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val listener = ComponentName(context, AugurNotificationListener::class.java)

    private val _music = MutableStateFlow(Simulator.music(context))
    val music: StateFlow<Music?> = _music.asStateFlow()

    // Only touched on the main thread.
    private var players: List<MediaController> = emptyList()
    /** The app whose music home last started or paused: it is remembered like a music app's. */
    private var worked: String? = null

    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }
    private val changes = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = read()
        override fun onMetadataChanged(metadata: MediaMetadata?) = read()
        override fun onSessionDestroyed() = read()
    }

    init {
        scope.launch {
            music.map { m -> m?.takeIf { it.playing && it.pkg in catalog.players }?.let { it.pkg to it.startedTs } }.distinctUntilChanged()
                .collectLatest { now -> if (now != null) note(now.first, now.second) }
        }
    }

    /** Notes that [pkg] has been playing since [from], until cancelled: it stopped. */
    private suspend fun note(pkg: String, from: Long) {
        delay(LISTENING_MS)
        val id = log.insertMusicPlay(MusicPlay(0, from, clock.millis(), pkg, sampler.sampleAndStore().id))
        try {
            while (true) { delay(NOTE_EVERY_MS); log.musicPlayedUntil(id, clock.millis()) } // Android may end Augur without a word
        } finally {
            withContext(NonCancellable) { log.musicPlayedUntil(id, clock.millis()) }
        }
    }

    internal fun start() = main.post {
        runCatching {
            manager.removeOnActiveSessionsChangedListener(sessions)
            manager.addOnActiveSessionsChangedListener(sessions, listener, main)
            watch(manager.getActiveSessions(listener))
        }.onFailure { Log.w(TAG, "can't follow the players", it) }
    }

    internal fun stop() = main.post {
        manager.removeOnActiveSessionsChangedListener(sessions)
        players.forEach { it.unregisterCallback(changes) }
        players = emptyList()
        _music.value = null
    }

    private fun watch(active: List<MediaController>) {
        players.forEach { it.unregisterCallback(changes) }
        players = active
        active.forEach { it.registerCallback(changes, main) }
        read()
    }

    /** The one that plays, else the one last heard, else a music app that is paused. */
    private fun read() {
        val last = _music.value?.pkg
        val quiet = players.filter { remembers(it.packageName) }
        val player = players.firstOrNull { it.playbackState.plays() } ?: quiet.firstOrNull { it.packageName == last } ?: quiet.firstOrNull()
        _music.value = _music.value.after(player?.playback()?.keepingCover(_music.value?.playback), clock.millis(), ::remembers)
    }

    private fun remembers(pkg: String) = pkg == worked || pkg in catalog.players

    // ---- working it

    private fun player(): MediaController? = _music.value?.let { m -> players.firstOrNull { it.packageName == m.pkg } }

    /** Pauses or goes on. False when its player is gone. */
    fun toggle(): Boolean {
        val p = player() ?: return false
        worked = p.packageName
        if (p.playbackState.plays()) p.transportControls.pause() else p.transportControls.play()
        return true
    }

    fun previous() { player()?.transportControls?.skipToPrevious() }
    fun next() { player()?.transportControls?.skipToNext() }
    fun seekTo(ms: Long) { player()?.transportControls?.seekTo(ms) }

    /**
     * Has [pkg] play from where it was left, without opening it. False when it can't be asked or stays
     * silent. An app that isn't running can only be reached through the play button of a headset, which
     * Android hands to whichever app played last.
     */
    suspend fun play(pkg: String): Boolean {
        val asked = withContext(Dispatchers.Main.immediate) {
            worked = pkg
            val player = players.firstOrNull { it.packageName == pkg }
            player?.transportControls?.play()
            player != null || players.isEmpty() && log.lastMusicApp() == pkg && pressPlay()
        }
        return asked && withTimeoutOrNull(ANSWER_MS) { music.first { it?.pkg == pkg && it.playing } } != null
    }

    private fun pressPlay(): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) audio.dispatchMediaKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY))
        return true
    }

    private companion object {
        const val TAG = "AugurMusic"
        /** Playing this long is listening, not a sound you tapped by accident. */
        const val LISTENING_MS = 60_000L
        const val NOTE_EVERY_MS = 5 * 60_000L
        /** How long a player gets to start. */
        const val ANSWER_MS = 5_000L
    }
}

/** Every read brings a new copy of the same picture: the one that is up stays while the song does. */
private fun Playback.keepingCover(last: Playback?): Playback =
    if (last != null && pkg == last.pkg && title == last.title && artist == last.artist && cover?.width == last.cover?.width) copy(cover = last.cover) else this

/** Playing, or on its way there: between two songs it hasn't stopped. */
private fun PlaybackState?.plays(): Boolean = this != null && state in setOf(
    PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING, PlaybackState.STATE_FAST_FORWARDING,
    PlaybackState.STATE_REWINDING, PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
)

private fun MediaController.playback(): Playback {
    val m = metadata
    val s = playbackState
    val can = s?.actions ?: 0
    fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> m?.getText(k)?.toString()?.takeIf { it.isNotBlank() } }
    return Playback(
        pkg = packageName,
        playing = s.plays(),
        title = text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE),
        artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
        cover = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON).firstNotNullOfOrNull { m?.getBitmap(it) },
        lengthMs = m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 },
        position = s?.takeIf { it.position >= 0 }?.let { Position(it.position, it.lastPositionUpdateTime, if (it.state == PlaybackState.STATE_PLAYING) it.playbackSpeed else 0f) },
        hasPrevious = can and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
        hasNext = can and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
        seeks = can and PlaybackState.ACTION_SEEK_TO != 0L,
    )
}
