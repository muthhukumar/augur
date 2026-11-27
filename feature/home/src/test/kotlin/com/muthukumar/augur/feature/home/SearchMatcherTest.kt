package com.muthukumar.augur.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchMatcherTest {
    private val apps = listOf("Team Chat", "Tasks", "Translate", "Sleep Timer", "Podcasts", "Photos", "Settings", "Calculator")

    @Test fun prefixBeatsWordStartBeatsFuzzy() {
        val ranked = SearchMatcher.rank(apps, "t", { it })
        // Prefix matches A–Z, then word-start ("Sleep Timer"), then fuzzy ("Settings", "Photos", "Podcasts", "Calculator").
        assertEquals(listOf("Tasks", "Team Chat", "Translate", "Sleep Timer"), ranked.take(4).map { it.first })
        assertEquals(MatchKind.WORD_START, ranked[3].second.kind)
        assertEquals(listOf(6), ranked[3].second.indices)
        assertEquals(MatchKind.FUZZY, ranked.last().second.kind)
    }

    @Test fun fuzzyIsAnInOrderSubsequence() {
        val m = SearchMatcher.match("Podcasts", "pdcs")!!
        assertEquals(MatchKind.FUZZY, m.kind)
        assertEquals(listOf(0, 2, 3, 5), m.indices)
        assertNull(SearchMatcher.match("Podcasts", "spd"))
    }

    @Test fun scoreBreaksTiesWithinAKind() {
        val p = mapOf("Tasks" to 0.1, "Team Chat" to 0.6, "Translate" to 0.3)
        val ranked = SearchMatcher.rank(listOf("Tasks", "Team Chat", "Translate"), "t", { it }) { p.getValue(it) }
        assertEquals(listOf("Team Chat", "Translate", "Tasks"), ranked.map { it.first })
    }

    @Test fun caseAccentsAndCamelCase() {
        assertEquals(MatchKind.PREFIX, SearchMatcher.match("Café", "cafe")!!.kind)
        assertEquals(MatchKind.WORD_START, SearchMatcher.match("TeamChat", "chat")!!.kind)
        assertNull(SearchMatcher.match("Maps", ""))
    }
}
