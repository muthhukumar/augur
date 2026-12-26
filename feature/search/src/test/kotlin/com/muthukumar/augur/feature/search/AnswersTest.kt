package com.muthukumar.augur.feature.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AnswersTest {
    private val tasks = app("Northstar")
    private val library = app("Atlas")
    private val seal = Asked(app("Seal"), null, locked = true)
    private val rent = Find("1", "Pay the rent", "Today")
    private val tide = Find("2", "Why tide tables are never wrong", "Article")

    @Test fun `an app that still looks keeps what it had, one that has answered doesn't`() {
        val before = Answers.of("t", listOf(Asked(tasks, listOf(rent)), Asked(library, listOf(tide)), seal), null)
        assertTrue(before.settled)
        val looking = Answers.of("ti", listOf(Asked(tasks, null), Asked(library, null), seal), before)
        assertFalse(looking.settled)
        assertEquals(listOf(listOf(rent), listOf(tide)), looking.apps.take(2).map { it.finds })
        val half = Answers.of("ti", listOf(Asked(tasks, emptyList()), Asked(library, null), seal), looking)
        assertEquals(listOf(emptyList<Find>(), listOf(tide)), half.apps.take(2).map { it.finds })
        assertEquals(listOf(library.key), half.order)
        assertFalse(half.settled)
        assertTrue(Answers.of("ti", listOf(Asked(tasks, emptyList()), Asked(library, listOf(tide)), seal), half).settled)
    }

    @Test fun `who had something first stays first`() {
        val first = Answers.of("t", listOf(Asked(tasks, null), Asked(library, listOf(tide))), null)
        assertEquals(listOf(library.key, tasks.key), Answers.of("t", listOf(Asked(tasks, listOf(rent)), Asked(library, listOf(tide))), first).order)
    }

    @Test fun `answers suit the same text with letters more or less, and no other`() {
        val answers = Answers.of("rent", emptyList(), null)
        assertEquals(listOf(true, true, true, false), listOf("ren", "Rent a", "rent", "tide").map(answers::suits))
    }
}
