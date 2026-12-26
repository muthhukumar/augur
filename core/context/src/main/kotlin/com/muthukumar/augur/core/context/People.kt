package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.AugurDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A person: their conversation shortcut, and the salted hash their notifications are logged under. */
data class Person(val shortcut: ShortcutEntry, val sender: String) {
    val key: String get() = shortcut.candKey
}

/**
 * People, not just apps. A cached conversation shortcut is a `pkg/shortcutId`
 * candidate like any shortcut. The listener logs each conversation notification's sender as a salted
 * hash of (app, shortcut id), so a person's shortcut and their messages match without a name being
 * stored.
 */
@Singleton
class PeopleSource @Inject constructor(
    private val catalog: AppCatalog,
    private val hasher: SenderHasher,
    private val db: AugurDatabase,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private var cached: Pair<List<ShortcutEntry>, List<Person>>? = null

    suspend fun all(): List<Person> {
        val shortcuts = catalog.people()
        return mutex.withLock {
            cached?.takeIf { it.first === shortcuts }?.second
                ?: shortcuts.map { Person(it, hasher.hash(it.pkg, it.id)) }.also { cached = shortcuts to it }
        }
    }

    /**
     * People used lately: opened through Augur, messaged, or their conversation changed (a message
     * either way) within [PEOPLE_RECENT_MS]. Someone you haven't talked to in weeks isn't offered.
     */
    suspend fun recent(people: List<Person>, now: Long = clock.millis(), heard: Map<String, Long>? = null): List<Person> {
        if (people.isEmpty()) return people
        val from = now - PEOPLE_RECENT_MS
        val opened = db.logDao().latestShortcutLaunches(from).associate { it.key to it.ts }
        val msgs = heard ?: lastHeard(now)
        return people.filter { p ->
            maxOf(opened[p.key] ?: 0L, msgs[p.sender] ?: 0L, p.shortcut.changedTs) >= from
        }
    }

    /** The newest notification per sender while they are still [recent], for ordering the People line. */
    suspend fun lastHeard(now: Long = clock.millis()): Map<String, Long> =
        db.logDao().latestBySender(now - PEOPLE_RECENT_MS).associate { it.sender to it.ts }
}

/** How long a person stays offered after you last opened, heard from or wrote to them. */
const val PEOPLE_RECENT_MS = 14L * 24 * 60 * 60 * 1000
