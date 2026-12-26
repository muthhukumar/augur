package com.muthukumar.augur.core.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class MusicTest {
    private fun song(pkg: String = "music", playing: Boolean = true) = Playback(pkg, playing, "Song", position = Position(0, 0, 0f))
    private val isMusic = { pkg: String -> pkg == "music" }

    @Test fun `a song that stops is remembered with when it stopped, however often its player says so`() {
        val playing = null.after(song(), 100, isMusic)!!
        assertEquals(100L to null, playing.startedTs to playing.stoppedTs)
        val stopped = playing.after(song(playing = false), 200, isMusic)!!
        assertEquals(200L, stopped.after(song(playing = false), 300, isMusic)!!.stoppedTs)
        assertEquals("the next time it plays is a new start", 400L, stopped.after(song(), 400, isMusic)!!.startedTs)
    }

    @Test fun `a player that closes leaves its song for a while, a video that stops leaves nothing`() {
        val gone = null.after(song(), 100, isMusic).after(null, 200, isMusic)!!
        assertEquals(200L, gone.stoppedTs)
        assertEquals(false, gone.playback.playing || gone.playback.hasNext)
        assertEquals("closing after a pause doesn't start the wait again", 150L, null.after(song(), 100, isMusic).after(song(playing = false), 150, isMusic).after(null, 200, isMusic)!!.stoppedTs)
        assertNull(null.after(song("video"), 100, isMusic).after(song("video", playing = false), 200, isMusic))
        assertNull(null.after(song("video"), 100, isMusic).after(null, 200, isMusic))
    }

    @Test fun `the next song of a playing app doesn't count as a new start, another app does`() {
        val first = null.after(song(), 100, isMusic)
        assertEquals(100L, first.after(song().copy(title = "Next"), 200, isMusic)!!.startedTs)
        assertEquals(200L, first.after(song("video"), 200, isMusic)!!.startedTs)
    }

    @Test fun `music paused long before home looked is not news`() {
        val now = 10_000_000_000L
        val found = null.after(song(playing = false), now, isMusic)!!
        assertEquals("a player that never played says boot", now - android.os.SystemClock.elapsedRealtime(), found.stoppedTs)
    }
}
