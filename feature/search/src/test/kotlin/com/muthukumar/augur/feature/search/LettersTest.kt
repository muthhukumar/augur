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
        assertEquals(listOf(0, 2, 5), az.starts)
        assertEquals(listOf("1Password", "✏️ Notes", "Earth", "Éclair", "Email", "Maps"), az.apps.map { it.label })
    }

    @Test fun `the letter of an app`() {
        val az = AzList(listOf("Amazon", "Calculator", "Calendar", "Maps").map(::app))
        assertNull(az.letterAt(-1))
        assertEquals(listOf(0, 1, 1, 2), (0..3).map(az::letterAt))
    }

    @Test fun `letters thin out when they don't fit`() {
        assertEquals(1, letterStep(26, height = 600f, letterHeight = 20f))
        assertEquals(2, letterStep(26, height = 300f, letterHeight = 20f))
        assertEquals(3, letterStep(26, height = 200f, letterHeight = 20f))
    }
}
