package com.muthukumar.augur.core.context

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import android.os.SystemClock
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Follows real sessions, and notes what was listened to. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class MusicPlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val time = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(time) + Job())
    private val t0 = 1_800_000_000_000L
    private val clock = object : Clock() {
        override fun instant(): Instant = Instant.ofEpochMilli(t0 + time.currentTime)
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = this
    }
    private lateinit var db: AugurDatabase
    private lateinit var player: MusicPlayer

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AugurDatabase::class.java).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run).setTransactionExecutor(Runnable::run).build()
        install("tunes", ApplicationInfo.CATEGORY_AUDIO)
        install("video", ApplicationInfo.CATEGORY_VIDEO)
        val catalog = AppCatalog(context, { db.logDao() }, clock, scope)
        val sampler = LiveSampler {
            ContextSnapshot(0, clock.millis(), 0, false, 7L, Motion.STILL, false, false, 2, null).let { it.copy(id = db.logDao().insertContext(it)) }
        }
        player = MusicPlayer(context, catalog, db.logDao(), sampler, clock, scope)
        advance(1)
    }

    @After fun tearDown() { scope.cancel(); db.close() }

    private fun install(pkg: String, category: Int) {
        val main = ComponentName(pkg, "$pkg.Main")
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(main)
        packages.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        packages.getInternalMutablePackageInfo(pkg).applicationInfo!!.category = category
    }

    private fun advance(ms: Long) {
        time.advanceTimeBy(ms)
        time.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        time.runCurrent()
    }

    private fun session(pkg: String): MediaController = MediaSession(context, pkg).controller.also { shadowOf(it).setPackageName(pkg) }

    private fun MediaController.say(state: Int, title: String = "Song") {
        shadowOf(this).setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000).build())
        val now = PlaybackState.Builder().setState(state, 1_000, 1f, SystemClock.elapsedRealtime()).setActions(PlaybackState.ACTION_SKIP_TO_NEXT).build()
        shadowOf(this).setPlaybackState(now)
        shadowOf(this).executeOnPlaybackStateChanged(now)
        advance(0)
    }

    private fun appear(controller: MediaController) {
        shadowOf(context.getSystemService(MediaSessionManager::class.java)).addController(controller)
        advance(0)
    }

    private fun heard() = runBlocking { db.logDao().musicSince(0) }

    @Test fun `it follows what plays, and notes how long you listened and where`() {
        player.start()
        val tunes = session("tunes")
        appear(tunes)
        tunes.say(PlaybackState.STATE_PLAYING)
        assertEquals("Song", player.music.value?.playback?.title)
        assertEquals(true to true, player.music.value!!.let { it.playing to it.playback.hasNext })

        advance(30_000)
        assertEquals("half a minute isn't listening yet", 0, heard().size)
        tunes.say(PlaybackState.STATE_BUFFERING, "Next song")
        tunes.say(PlaybackState.STATE_PLAYING, "Next song")
        advance(20 * 60_000)
        tunes.say(PlaybackState.STATE_PAUSED, "Next song")
        assertEquals(false, player.music.value!!.playing)
        val play = heard().single()
        assertEquals("tunes" to 7L, play.pkg to play.placeId)
        assertEquals("from the first song to the pause", 20 * 60_000L + 30_000, play.untilTs - play.ts)
    }

    @Test fun `a video shows while it plays and is never noted as listening`() {
        player.start()
        val video = session("video")
        appear(video)
        video.say(PlaybackState.STATE_PLAYING)
        assertEquals("video", player.music.value?.pkg)
        advance(5 * 60_000)
        video.say(PlaybackState.STATE_PAUSED)
        assertNull(player.music.value)
        assertEquals(0, heard().size)
    }

    @Test fun `music that plays comes before music that is paused`() {
        player.start()
        val tunes = session("tunes")
        val video = session("video")
        appear(tunes)
        appear(video)
        tunes.say(PlaybackState.STATE_PAUSED)
        video.say(PlaybackState.STATE_PLAYING)
        assertEquals("video", player.music.value?.pkg)
        video.say(PlaybackState.STATE_PAUSED)
        assertEquals("tunes", player.music.value?.pkg)
    }
}
