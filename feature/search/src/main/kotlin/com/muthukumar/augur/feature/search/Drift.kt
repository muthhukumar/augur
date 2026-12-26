package com.muthukumar.augur.feature.search

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext

/** A place between the field and the results: [among] is 0 in the field, 1 among the results. All in dp. */
internal data class At(val x: Float, val y: Float, val size: Float, val among: Float) {
    /** The same place, smaller around its middle: how a result looks as it appears and as it goes. */
    fun smaller() = At(x + size * (1 - SMALL) / 2, y + size * (1 - SMALL) / 2, size * SMALL, among)
    /** Fallen out of the field. */
    fun fallen() = At(x, y + FALL, size * SHRUNK, among)
    fun into(a: FloatArray) { a[0] = x; a[1] = y; a[2] = size; a[3] = among }

    private companion object {
        const val SMALL = .8f
        /** How far an app falls that doesn't match, and how small it gets on the way. */
        const val FALL = 70f
        const val SHRUNK = .7f
    }
}

/**
 * A thing's place while it moves, and how much of it is [there]. Read it where layers are placed or drawn, after [frame]:
 * then only its layer follows, and nothing is composed or laid out again.
 */
@Stable
internal class Piece(from: At, there: Float, here: Boolean) {
    private val now = floatArrayOf(from.x, from.y, from.size, from.among, there)
    private val speed = FloatArray(now.size)
    private val goal = now.copyOf()
    private var still = true

    val x get() = now[0]
    val y get() = now[1]
    val size get() = now[2]
    val among get() = now[3]
    val there get() = now[4]
    val at get() = At(x, y, size, among)

    /** Whether it is meant to be on the page. */
    var here = here
        private set

    /** Out of sight: not drawn, not touched and not read out. */
    var gone by mutableStateOf(!here && there == 0f)
        private set

    /** Changes with every move. */
    var frame by mutableIntStateOf(0)
        private set

    /** Goes to [to]. One that can't be seen isn't fetched from where it was last: it appears from [near], next to its place. */
    fun come(to: At, near: At) {
        if (gone) { near.into(now); now[THERE] = 0f; speed.fill(0f) }
        aim(to, here = true)
    }

    /** Leaves the page. A result fades where it stands; an app of the field falls out of it. */
    fun leave(from: At) {
        if (!here) return
        aim(if (goal[AMONG] == 1f) At(goal[0], goal[1], goal[2], 1f).smaller() else from.fallen(), here = false)
    }

    fun aim(to: At, here: Boolean) {
        this.here = here
        if (here) gone = false
        to.into(goal); goal[THERE] = if (here) 1f else 0f
        still = now.contentEquals(goal) && speed.all { it == 0f }
    }

    /** Goes on for [seconds] on a spring of [pull] that never swings past its goal. False once it is there. */
    fun step(seconds: Float, pull: Float): Boolean {
        if (still) return false
        val usual = exp(-pull * seconds)
        still = true
        for (i in now.indices) {
            // What leaves is out of the way before the others are at their places.
            val quick = i == THERE && !here
            val pull = if (quick) pull * QUICK else pull
            val left = if (quick) exp(-pull * seconds) else usual
            val off = now[i] - goal[i]
            val c = speed[i] + pull * off
            now[i] = goal[i] + (off + c * seconds) * left
            speed[i] = (speed[i] - pull * c * seconds) * left
            if (abs(now[i] - goal[i]) > CLOSE[i] || abs(speed[i]) > CLOSE[i] * 10) still = false
        }
        if (still) { goal.copyInto(now); speed.fill(0f) }
        if (!here && there < .01f) gone = true
        frame++
        return !still
    }

    private companion object {
        /** As near as this is there: a tenth of a dp, and as little as that for the ones that count in shares. */
        val CLOSE = floatArrayOf(.1f, .1f, .1f, .0002f, .004f)
        const val AMONG = 3
        const val THERE = 4
        const val QUICK = 1.6f
    }
}

/** The one clock everything on the page moves by. */
internal class Drift(stiffness: Float) {
    private val pull = sqrt(stiffness)
    private var last = 0L

    /** Moves [pieces] until all are where they should be; [onFrame] comes after each step. */
    suspend fun run(pieces: Collection<Piece>, onFrame: () -> Unit) {
        val slow = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        do {
            val moving = withFrameNanos { now ->
                // A new letter goes on from the last frame; after a rest the first frame is the start.
                val since = (now - last).takeIf { it in 0..RESTED } ?: 0L
                last = now
                val seconds = if (slow == 0f) END else since / 1e9f / slow
                var any = false
                for (p in pieces) if (p.step(seconds, pull)) any = true
                onFrame()
                any
            }
        } while (moving)
    }

    private companion object {
        const val RESTED = 100_000_000L
        /** Long enough for any spring here to have ended. */
        const val END = 10f
    }
}

/**
 * How much room the page has. The keyboard slides over many frames, but what stands where is decided once, for where the
 * keyboard will stop: so nothing is laid out anew on the way.
 */
@Stable
internal class Room(window: IntSize) {
    /** This very moment. */
    var now by mutableStateOf(window)
        private set
    /** Where the page's height will stop. */
    var soon by mutableIntStateOf(lastTight ?: window.height)
        private set
    /** Its height with the keyboard up; without one, all of it. The apps keep their places when the keyboard goes. */
    var tight by mutableIntStateOf(soon)
        private set
    private var up = false
    private var coming = lastTight != null

    /** The page is [size] while the keyboard covers [ime] of the [target] it goes to; [bar] is Android's own at the bottom. */
    fun sized(size: IntSize, ime: Int, target: Int, bar: Int) {
        now = size
        val settled = size.height + max(ime, bar) - max(target, bar)
        if (target > 0) { up = true; lastTight = settled; tight = settled; soon = settled }
        else if (up) soon = settled
        else if (!coming) { tight = settled; soon = settled }
    }

    /** The keyboard would have started by now: with none, all the room is the page's. */
    fun waited() {
        coming = false
        if (up) return
        lastTight = null
        tight = now.height
        soon = now.height
    }

    companion object {
        /** How long the keyboard may take to start. */
        const val WAIT_MS = 600L
        /** Its height the last time the keyboard was up, for the first frame of the next time. */
        private var lastTight: Int? = null
    }
}
