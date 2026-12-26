package com.muthukumar.augur.feature.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Labels whose case or accent folding changes their length used to be unsearchable. */
class SearchMatcherRegressionTest {
    @Test fun `a label with an emoji variation selector still matches`() {
        // U+FE0F is a combining mark, so folding drops it and the label used to be skipped entirely.
        val m = SearchMatcher.match("✏️ Notes", "notes")
        assertNotNull(m)
        assertEquals(MatchKind.WORD_START, m!!.kind)
        assertEquals(listOf(3, 4, 5, 6, 7), m.indices)
    }

    @Test fun `a decomposed accent in the label still matches, with the right highlight`() {
        val label = "Café Maps" // "Café Maps" in NFD: 10 chars
        val m = SearchMatcher.match(label, "maps")
        assertNotNull(m)
        assertEquals(MatchKind.WORD_START, m!!.kind)
        assertEquals(listOf(6, 7, 8, 9), m.indices)
        val cafe = SearchMatcher.match(label, "cafe")!!
        assertEquals(MatchKind.PREFIX, cafe.kind)
        assertEquals(listOf(0, 1, 2, 3), cafe.indices)
    }

    @Test fun `accents in the query and the label fold both ways`() {
        assertEquals(MatchKind.PREFIX, SearchMatcher.match("Café", "cafe")!!.kind)
        assertEquals(MatchKind.PREFIX, SearchMatcher.match("Cafe", "café")!!.kind)
    }

    @Test fun `folded labels match the same as one-off labels`() {
        val labels = listOf("Café Maps", "✏️ Notes", "TeamChat", "İstanbul", "1Password", "Podcasts", "Café Maps")
        val queries = listOf("cafe", "maps", "notes", "chat", "istanbul", "pass", "pdcs", "écl", " ", "", "MA")
        for (label in labels) for (query in queries) {
            assertEquals(
                "label=$label query=$query",
                SearchMatcher.match(label, query),
                SearchMatcher.matchPrepared(SearchMatcher.prepare(label), SearchMatcher.foldQuery(query)),
            )
        }
        val prepared = SearchMatcher.prepareAll(labels) { it }
        for (query in queries) {
            assertEquals(SearchMatcher.rank(labels, query, { it }), SearchMatcher.rankPrepared(prepared, query))
        }
    }

    @Test fun `prepared actions match the same as one-off actions`() {
        val keywords = "torch light lamp"
        val prepared = SearchMatcher.prepareAction("Flashlight", keywords)
        for (query in listOf("fla", "tor", "fsh", "t", " ", "", "LIGHT")) {
            assertEquals(
                "query=$query",
                SearchMatcher.matchAction("Flashlight", keywords, query),
                SearchMatcher.matchAction(prepared, SearchMatcher.foldQuery(query)),
            )
        }
    }
}
