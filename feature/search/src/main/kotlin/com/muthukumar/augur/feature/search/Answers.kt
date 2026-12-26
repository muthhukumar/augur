package com.muthukumar.augur.feature.search

/**
 * What his own apps said to [query], and in which [order] they first had something. [settled] once each has answered.
 */
internal class Answers(val query: String, val apps: List<Asked>, val order: List<String>, val settled: Boolean) {
    /** Still good to show for [text], which is the same with some letters more or less. */
    fun suits(text: String) = text.startsWith(query, ignoreCase = true) || query.startsWith(text, ignoreCase = true)

    companion object {
        /** [apps] on [query]. One that still looks keeps what it had [before]: or its finds would go and come back with every letter. */
        fun of(query: String, apps: List<Asked>, before: Answers?): Answers {
            val had = before?.apps.orEmpty().associateBy { it.app.key }
            val known = apps.map { if (it.finds != null || it.locked) it else it.copy(finds = had[it.app.key]?.finds) }
            val with = known.filter { !it.finds.isNullOrEmpty() }.map { it.app.key }
            return Answers(query, known, before?.order.orEmpty().filter { it in with }.union(with).toList(), apps.none { it.finds == null && !it.locked })
        }
    }
}

/** Neither the phone nor his apps have anything: what is left is the web, the store, and what he could allow. */
internal val List<SearchResult>.bare: Boolean
    get() = firstOrNull().let { it == null || it is SearchResult.Web || it is SearchResult.Store || it is SearchResult.AllowContacts }
