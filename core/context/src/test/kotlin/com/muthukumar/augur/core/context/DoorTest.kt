package com.muthukumar.augur.core.context

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class DoorTest {
    /** Answers what it is told to; null is an app that can't be reached. */
    class App : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? { asked.value++; return answer }
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private companion object { var answer: Bundle? = null; val asked = MutableStateFlow(0) }

    @Test fun `an app that doesn't answer hasn't nothing to say, and one that is signed out has`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Robolectric.setupContentProvider(App::class.java, "test.augur")
        shadowOf(context.packageManager).addOrUpdateProvider(ProviderInfo().apply { packageName = "test"; name = "test.App"; authority = "test.augur" })
        val hour = 3_600_000L
        val visits = MutableStateFlow(hour)
        val heard = mutableListOf<String?>()
        answer = bundleOf("ready" to true, "text" to "Read this")
        val listening = Door(context, "test.augur").live("tonight", visits) { it.getString("text") }.onEach { heard += it }.launchIn(this)
        suspend fun comesHome(answers: Bundle?) {
            val before = asked.value
            answer = answers
            visits.value += hour
            withTimeout(5_000) { asked.first { it > before } }
            delay(100)
        }
        withTimeout(5_000) { asked.first { it > 0 } }
        delay(100)
        comesHome(null)
        assertEquals(listOf(null, "Read this"), heard)
        comesHome(bundleOf("ready" to true, "text" to "Read that"))
        assertEquals("Read that", heard.last())
        comesHome(bundleOf("ready" to false))
        assertEquals(null, heard.last())
        listening.cancel()
    }
}
