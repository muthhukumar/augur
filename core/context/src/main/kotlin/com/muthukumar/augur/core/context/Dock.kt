package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.HomeLayout
import javax.inject.Inject
import kotlin.math.abs

/**
 * The dock, stored as `AppMeta.pinnedSlot` (0-based). The layout's dock size decides how many slots
 * show; a pin past it stays stored, so making the dock bigger again brings it back.
 */
class DockStore @Inject constructor(private val homeDao: HomeDao, private val catalog: AppCatalog) {
    /** Changes the whole dock, all [HomeLayout.MAX_DOCK] slots of it (null = empty). Apps that leave it are unpinned. */
    suspend fun update(change: (List<String?>) -> List<String?>) {
        val stored = homeDao.appMetaList()
        val before = slots(stored, HomeLayout.MAX_DOCK)
        val after = change(before)
        if (after == before) return
        val meta = stored.associateBy { it.pkg }
        val gone = stored.filter { it.pinnedSlot != null && it.pkg !in after }.map { it.copy(pinnedSlot = null) }
        val put = after.mapIndexedNotNull { slot, pkg ->
            if (pkg == null) null
            else (meta[pkg] ?: catalog.find(pkg).let { AppMeta(pkg, it?.label ?: pkg, it?.installedTs ?: 0L, null, emptyList()) }).copy(pinnedSlot = slot)
        }
        homeDao.upsertAppMeta(gone + put)
    }

    /** The stored dock as [size] slots. */
    fun slots(meta: List<AppMeta>, size: Int): List<String?> = List(size) { slot -> meta.firstOrNull { it.pinnedSlot == slot }?.pkg }
}

/** What moving an app does to the dock. The first [shown] slots are on screen. */
object DockSlots {
    /** The app in slot [from] goes to [to]: an empty slot takes it, else the apps in between make room. */
    fun move(dock: List<String?>, from: Int, to: Int): List<String?> = dock.toMutableList().apply {
        if (this[to] == null) { this[to] = this[from]; this[from] = null } else add(to, removeAt(from))
    }

    /** [pkg] joins at [slot]. The others make room while a slot is free; in a full dock it takes the place of what was there. */
    fun put(dock: List<String?>, pkg: String, slot: Int, shown: Int): List<String?> {
        val was = dock.indexOf(pkg)
        if (was in 0 until shown) return if (was == slot) dock else move(dock, was, slot)
        val out = dock.map { it.takeIf { it != pkg } }.toMutableList()
        val free = (0 until shown).filter { out[it] == null }.minByOrNull { abs(it - slot) }
        if (free == null) out[slot] = pkg else { out.removeAt(free); out.add(slot, pkg) }
        return out
    }
}
