package com.muthukumar.augur.feature.home

import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Process
import androidx.compose.ui.geometry.Rect
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.toCtx
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Ranked
import java.time.Instant
import java.time.ZoneOffset

/** Tuesday 24 Nov 2026, 09:30 UTC. */
internal val T0 = Instant.parse("2026-11-24T09:30:00Z").toEpochMilli()

internal val SNAPSHOT = ContextSnapshot(0, T0, HourOfWeek.of(T0, ZoneOffset.UTC), false, 7L, Motion.STILL, false, false, 2, null, null)

internal fun app(pkg: String, label: String = pkg) = AppEntry(pkg, label, ComponentName(pkg, "$pkg.Main"), Process.myUserHandle(), 0L)

internal fun entry(pkg: String, slot: Int, p: Double = .1, label: String = pkg, why: String? = null) = RowEntry(Ranked(Cand(pkg), p, null, slot), app(pkg, label), null, why)

internal fun row(vararg keys: String?, p: List<Double> = emptyList()) = LiveRow(
    slots = keys.mapIndexed { i, k -> k?.let { entry(it, i + 1, p.getOrElse(i) { .1 }) } }, more = emptyList(),
    p = emptyMap(), widgets = emptyList(), ctx = SNAPSHOT.toCtx(), snapshot = SNAPSHOT, placeName = null,
)

/** Remembers what was touched. */
internal open class FakeTouch : HomeTouch {
    val did = mutableListOf<String>()
    var held: Held? = null
    override suspend fun icon(app: AppEntry, px: Int): Bitmap? = null
    override suspend fun sign(app: AppEntry, px: Int): Bitmap? = null
    override suspend fun icon(shortcut: ShortcutEntry, px: Int): Bitmap? = null
    override fun open(entry: RowEntry, at: Rect?) { did += "open ${entry.key}" }
    override fun open(app: AppEntry, slot: Int, at: Rect?) { did += "dock ${app.pkg}" }
    override fun use(tile: Tile, at: Rect?) { did += "use ${tile.id}" }
    override fun hold(held: Held) { this.held = held; did += "hold" }
    override fun carry(carried: Carried, x: Float, y: Float) { if (did.last() != "carry") did += "carry" }
    override fun letGo(land: Boolean) { did += if (land) "land" else "cancel" }
    override fun chooseDockApp(slot: Int) { did += "choose $slot" }
    override fun search() { did += "search" }
}
