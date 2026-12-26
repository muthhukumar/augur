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
        val match: MatchKind
        /** How likely it is right now; breaks ties. */
        val p: Double
    }

    data class App(val app: AppEntry, override val match: MatchKind, override val p: Double) : Named {
        override val key get() = "app:${app.key}"
        override val label get() = app.label
    }

    data class Shortcut(val shortcut: ShortcutEntry, override val match: MatchKind, override val p: Double) : Named {
        override val key get() = "shortcut:${shortcut.key}"
        override val label get() = shortcut.label
    }

    data class Action(val tile: Tile, override val match: MatchKind) : Named {
        override val key get() = "tile:${tile.id}"
        override val label get() = tile.label
        override val p get() = 0.0
    }

    data class Page(val page: SettingsPage, override val match: MatchKind) : Named {
        override val key get() = "page:${page.name}"
        override val label get() = page.label
        override val p get() = 0.0
    }

    data class Person(val contact: Contact, val how: Reach, override val match: MatchKind) : Named {
        override val key get() = "contact:${contact.id}"
        override val label get() = contact.name
        override val p get() = 0.0
    }

    /** Something one of his own apps found. */
    data class Found(val app: AppEntry, val find: Find) : SearchResult {
        override val key get() = "found:${app.pkg}:${find.id}"
    }

    /** A locked app that likely has what he wants; his finger opens it. */
    data class Locked(val app: AppEntry, val query: String) : SearchResult {
        override val key get() = "locked:${app.pkg}"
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
 * What his own apps answered, kept with the rest of what search found. A likely locked app is first unless an app
 * or an action starts with what is typed. Their finds come after the names that match well and before the ones that
 * only roughly do, the web and the store, but never before what is first already. A find answered late stays further
 * from the field than the ones already there.
 */
internal fun List<SearchResult>.withAsked(asked: List<Asked>, order: List<String>, query: String): List<SearchResult> {
    if (asked.isEmpty()) return this
    val byKey = asked.associateBy { it.app.key }
    val finds = (order + asked.map { it.app.key }).distinct().flatMap { key ->
        byKey[key]?.let { a -> a.finds.orEmpty().map { SearchResult.Found(a.app, it) } }.orEmpty()
    }.distinctBy { it.key }
    val locked = asked.filter { it.locked && it.likely }.map { SearchResult.Locked(it.app, query) }
    // Nothing here has it: then a locked app may, after the web.
    if (finds.isEmpty() && locked.isEmpty()) return if (none { it is SearchResult.Named || it is SearchResult.Do || it is SearchResult.Draft }) take(1) + asked.filter { it.locked }.map { SearchResult.Locked(it.app, query) } + drop(1) else this
    val weaker = indexOfFirst { it is SearchResult.Web || it is SearchResult.Store || it is SearchResult.Named && !it.match.close }.let { if (it < 0) size else it }
    val at = if (firstOrNull() is SearchResult.Named) weaker.coerceAtLeast(1) else weaker
    val before = subList(0, at)
    val after = subList(at, size)
    val prefix = before.any {
        when (it) {
            is SearchResult.App -> it.match == MatchKind.PREFIX
            is SearchResult.Action -> it.match == MatchKind.PREFIX
            else -> false
        }
    }
    return buildList(size + finds.size + locked.size) {
        if (!prefix) addAll(locked)
        addAll(before)
        if (prefix) addAll(locked)
        addAll(finds)
        addAll(after)
    }.distinctBy { it.key }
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
        val close = named.filter { it.match.close }
        val out = ArrayList<SearchResult>()
        out += asked
        val found = asked.isNotEmpty() || close.isNotEmpty()
        if (!found && !contactsAllowed && person != null) out += SearchResult.AllowContacts(person)
        // Nearly every name has the first letter somewhere: they would all come down for it, and leave with the next one.
        out += named.filter { it.match != MatchKind.SCATTERED }.ifEmpty { named }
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
        SearchMatcher.matchPrepared(name, q)?.takeIf { it.close }?.let { SearchResult.Person(contact, how, it) }
    }.sortedWith(ORDER).take(max)

    private companion object {
        val ORDER = compareBy<SearchResult.Named> { it.match.ordinal }.thenByDescending { it.p }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
        /** A letter or two would bring up most of the address book and of the settings. */
        const val MIN_PERSON = 2
        const val MIN_PAGE = 3
        const val MAX_PEOPLE = 3
        const val MAX_ASKED = 8
    }
}
