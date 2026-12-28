package com.muthukumar.augur.core.context

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
class BrainTest {
    class Door : ContentProvider() {
        var answer: () -> Bundle? = { null }
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = answer().also { assertEquals("brain", method) }
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    /** Watching Ascend never ends, so no answer is one that didn't come in this time. */
    private companion object { const val WAIT_MS = 2_000L }

    private fun says(answer: () -> Bundle?): Brain? = runBlocking {
        val door = Robolectric.buildContentProvider(Door::class.java).create("${Ascend.PKG}.augur").get()
        ShadowContentResolver.registerProviderInternal("${Ascend.PKG}.augur", door)
        door.answer = answer
        withTimeoutOrNull(WAIT_MS) { Ascend(ApplicationProvider.getApplicationContext<Context>()).brain(flowOf(60_000L)).first { it != null } }
    }

    @Test fun `Ascend says how much is left, and which app went past its limit in the red zone`() {
        assertEquals(Brain(62, red = false, null), says { bundleOf("ready" to true, "left" to 62, "start" to 90, "red" to false) })
        assertEquals(Brain(9, red = true, null), says { bundleOf("ready" to true, "left" to 9, "start" to 90, "red" to true) })
        assertEquals(
            Brain(14, red = true, OverLimit("yt", "YouTube", 25, 90)),
            says { bundleOf("ready" to true, "left" to 14, "start" to 90, "red" to true, "pkg" to "yt", "label" to "YouTube", "over" to 25, "limit" to 90) },
        )
    }

    @Test fun `without an answer home has no water`() {
        assertEquals(null, says { bundleOf("ready" to false) })
        assertEquals(null, says { null })
        assertEquals("not allowed", null, says { throw SecurityException("no") })
    }

    @Test fun `a changed app drops its own pictures and no other's`() {
        val changed = arrayOf("com.a")
        for (key in listOf("com.a/.Main#0@144", "sign:com.a/.Main#0@144", "com.a/compose#0@96")) assertTrue(key, isPictureOf(key, changed))
        for (key in listOf("com.ab/.Main#0@144", "sign:com.ab/.Main#0@144", "com.b/com.a#0@96")) assertFalse(key, isPictureOf(key, changed))
    }
}
