package com.muthukumar.augur.feature.search

import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.context.Tile
import java.time.ZonedDateTime

/** One row of what search found. */
sealed interface SearchResult {
    val key: String

    /** Something on the phone whose name matches. */
    sealed interface Named : SearchResult {
        val label: String
        val match: Match
        /** How likely it is right now; breaks ties. */
        val p: Double
    }

    data class App(val app: AppEntry, override val match: Match, override val p: Double) : Named {
        override val key get() = "app:${app.key}"
        override val label get() = app.label
    }

    data class Shortcut(val shortcut: ShortcutEntry, override val match: Match, override val p: Double) : Named {
        override val key get() = "shortcut:${shortcut.key}"
        override val label get() = shortcut.label
    }

    data class Action(val tile: Tile, override val match: Match) : Named {
        override val key get() = "tile:${tile.id}"
        override val label get() = tile.label
        override val p get() = 0.0
    }

    data class Page(val page: SettingsPage, override val match: Match) : Named {
        override val key get() = "page:${page.name}"
        override val label get() = page.label
        override val p get() = 0.0
    }

    data class Person(val contact: Contact, val how: Reach, override val match: Match) : Named {
        override val key get() = "contact:${contact.id}"
        override val label get() = contact.name
        override val p get() = 0.0
    }

    /** An alarm, a timer, a sum or a typed number. */
    data class Do(val ask: Ask.Ready) : SearchResult {
        override val key get() = "do"
    }

    /** An alarm still being typed; [ask] says what is missing. */
    data class Draft(val ask: Ask.AlarmDraft) : SearchResult {
        override val key get() = "draft"
    }

    /** Offers to look in the address book, for [person] when the query names one. */
    data class AllowContacts(val person: Ask.Person?) : SearchResult {
        override val key get() = "contacts"
    }

    data class Web(val text: String) : SearchResult {
        override val key get() = "web"
    }

    data class Store(val text: String) : SearchResult {
        override val key get() = "store"
    }
}

/**
 * What search looks through, with names and keywords folded once, so each query only runs the match and
 * the sort. Build and query it off the main thread. [complete] is false while something is still being
 * read: until then search doesn't say that nothing matches.
 */
internal class SearchIndex(
    apps: List<AppEntry>,
    shortcuts: List<ShortcutEntry>,
    contacts: List<Contact>,
    private val contactsAllowed: Boolean,
    private val complete: Boolean = true,
    tiles: List<Tile> = Tile.entries,
    pages: List<SettingsPage> = SettingsPage.entries,
) {
    private val apps = SearchMatcher.prepareAll(apps) { it.label }
    private val shortcuts = SearchMatcher.prepareAll(shortcuts) { it.label }
    private val contacts = SearchMatcher.prepareAll(contacts) { it.name }
    private val tiles = tiles.map { it to SearchMatcher.prepareAction(it.label, it.keywords) }
    private val pages = pages.map { it to SearchMatcher.prepareAction(it.label, it.keywords) }

    /** What to show for [query], best first. Never empty once the index is [complete]. */
    fun results(query: String, now: ZonedDateTime, likelihood: (String) -> Double): List<SearchResult> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        val ask = parseAsk(text, now)
        val person = ask as? Ask.Person
        val asked = when {
            person != null -> people(SearchMatcher.foldQuery(person.name), person.how, MAX_ASKED)
            ask is Ask.Ready -> listOf(SearchResult.Do(ask))
            ask is Ask.AlarmDraft -> listOf(SearchResult.Draft(ask))
            else -> emptyList()
        }
        val named = named(text, likelihood)
        val close = named.filter { it.match.kind != MatchKind.FUZZY }
        val out = ArrayList<SearchResult>()
        out += asked
        val found = asked.isNotEmpty() || close.isNotEmpty()
        if (!found && !contactsAllowed && person != null) out += SearchResult.AllowContacts(person)
        out += named
        if (complete) {
            if (!found) out += SearchResult.Web(text)
            if (asked.isEmpty() && close.none { it is SearchResult.App } && text.count { it.isLetter() } > 1) out += SearchResult.Store(text)
            if (!found && !contactsAllowed && person == null && looksLikeName(text)) out += SearchResult.AllowContacts(null)
        }
        // "call taxi" finds a contact named Call Taxi both ways.
        return out.distinctBy { it.key }
    }

    /** Names that match [query]: match kind, then how likely it is now, then A–Z. */
    fun named(query: String, likelihood: (String) -> Double): List<SearchResult.Named> {
        val q = SearchMatcher.foldQuery(query)
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<SearchResult.Named>()
        for ((app, name) in apps) SearchMatcher.matchPrepared(name, q)?.let { out += SearchResult.App(app, it, likelihood(app.pkg)) }
        for ((s, name) in shortcuts) SearchMatcher.matchPrepared(name, q)?.let { out += SearchResult.Shortcut(s, it, likelihood(s.candKey)) }
        for ((tile, name) in tiles) SearchMatcher.matchAction(name, q)?.let { out += SearchResult.Action(tile, it) }
        if (q.length >= MIN_PAGE) for ((page, name) in pages) SearchMatcher.matchAction(name, q)?.let { out += SearchResult.Page(page, it) }
        if (q.length >= MIN_PERSON) out += people(q, Reach.CALL, MAX_PEOPLE)
        return out.sortedWith(ORDER)
    }

    /** The first [max] in the address book whose name, or a word of it, starts with [q]. */
    private fun people(q: String, how: Reach, max: Int): List<SearchResult.Person> = contacts.mapNotNull { (contact, name) ->
        SearchMatcher.matchPrepared(name, q)?.takeIf { it.kind != MatchKind.FUZZY }?.let { SearchResult.Person(contact, how, it) }
    }.sortedWith(ORDER).take(max)

    private companion object {
        val ORDER = compareBy<SearchResult.Named> { it.match.kind.ordinal }.thenByDescending { it.p }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
        /** A letter or two would bring up most of the address book and of the settings. */
        const val MIN_PERSON = 2
        const val MIN_PAGE = 3
        const val MAX_PEOPLE = 3
        const val MAX_ASKED = 8
    }
}
