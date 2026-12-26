package com.muthukumar.augur.feature.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class LettersTest {
    @Test fun `accents fold and the rest is under a hash`() {
        assertEquals(listOf('E', 'E', 'M', '#', '#', '#'), listOf("Éclair", "earth", "  Maps", "1Password", "", "✏️ Notes").map(::azLetter))
    }

    @Test fun `a letter that comes back in the list joins its own`() {
        val az = AzList(listOf("1Password", "Earth", "Éclair", "Email", "Maps", "✏️ Notes").map(::app))
        assertEquals(listOf('#', 'E', 'M'), az.letters)
        assertEquals(listOf(0, 3, 7), az.starts)
        for ((i, at) in az.starts.withIndex()) assertEquals(AzRow.Letter(az.letters[i]), az.rows[at])
        assertEquals(az.rows.size, az.rows.distinctBy { it.key }.size)
    }

    @Test fun `the letter for a row`() {
        val az = AzList(listOf("Amazon", "Maps").map(::app))
        assertNull(az.letterAt(-1))
        assertEquals(listOf(0, 0, 1, 1), (0..3).map(az::letterAt))
    }

    @Test fun `apps are one list without letter headings`() {
        val az = AzList(listOf("Amazon", "Calculator", "Calendar", "Maps").map(::app))
        assertEquals(listOf("Amazon", "Calculator", "Calendar", "Maps"), az.apps.map { it.label })
        assertEquals(listOf(0, 1, 3), az.appStarts)
        assertNull(az.appLetterAt(-1))
        assertEquals(listOf(0, 1, 1, 2), (0..3).map(az::appLetterAt))
    }

    @Test fun `letters thin out when they don't fit`() {
        assertEquals(1, letterStep(26, height = 600f, letterHeight = 20f))
        assertEquals(2, letterStep(26, height = 300f, letterHeight = 20f))
        assertEquals(3, letterStep(26, height = 200f, letterHeight = 20f))
    }
}
