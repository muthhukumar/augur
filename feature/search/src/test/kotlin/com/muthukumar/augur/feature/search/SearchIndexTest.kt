package com.muthukumar.augur.feature.search

import android.app.SearchManager
import android.content.Intent
import android.provider.AlarmClock
import com.muthukumar.augur.core.context.Contact
import com.muthukumar.augur.core.context.ShortcutEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SearchIndexTest {
    private val now = ZonedDateTime.parse("2026-12-26T21:40:00+05:30[Asia/Kolkata]")
    private val apps = listOf("Amazon", "Calculator", "Calendar", "Clock", "Maps", "Sleep Timer", "WhatsApp").map(::app)
    private val book = listOf(contact(1, "Amma"), contact(2, "Karthik Raja"), contact(3, "Ravi Karthik"))

    private fun rows(
        query: String, contacts: List<Contact> = book, allowed: Boolean = true, shortcuts: List<ShortcutEntry> = emptyList(),
        complete: Boolean = true, p: Map<String, Double> = emptyMap(),
    ): List<String> = SearchIndex(apps, shortcuts, if (allowed) contacts else emptyList(), allowed, complete)
        .results(query, now) { p[it] ?: 0.0 }.map(::name)

    private fun name(r: SearchResult) = when (r) {
        is SearchResult.Person -> "${r.how} ${r.label}"
        is SearchResult.Named -> r.label
        is SearchResult.Do -> "do"
        is SearchResult.Draft -> "draft"
        is SearchResult.AllowContacts -> "allow"
        is SearchResult.Found -> "found ${r.app.label} ${r.find.id}"
        is SearchResult.Locked -> "locked ${r.app.label}"
        is SearchResult.Web -> "web"
        is SearchResult.Store -> "store"
    }

    @Test fun `how it matches comes first, then how likely it is, then the alphabet`() {
        assertEquals(listOf("Calculator", "Calendar"), rows("cal").take(2))
        assertEquals(listOf("Calendar", "Calculator"), rows("cal", p = mapOf("test.calendar" to .4, "test.calculator" to .1)).take(2))
        // However likely, a word inside the name stays behind a name that starts with it.
        assertEquals(listOf("Timer", "Sleep Timer"), rows("tim", p = mapOf("test.sleeptimer" to .9)).take(2))
    }

    @Test fun `what only has the letters somewhere waits until nothing fits better`() {
        assertEquals("nearly every name has an a", listOf("Amazon"), rows("a").filter { it in setOf("Amazon", "Maps", "Calendar", "Clock") })
        // Its first letter was typed, so it was there already and stays.
        assertEquals("Calculator", rows("clr").first())
        assertEquals("WhatsApp", rows("happ").first())
    }

    @Test fun `something to do comes before what matches by name`() {
        assertEquals("do", rows("timer 10").first())
        assertEquals("do", rows("12*450").first())
        assertEquals(listOf("do"), rows("12*450"))
    }

    @Test fun `an unfinished alarm stays offered while typing`() {
        assertEquals(listOf("draft"), rows("alarm 7:3"))
        assertEquals(listOf("draft"), rows("alarm 7:"))
        assertEquals(listOf("do"), rows("alarm 7:30"))
    }

    @Test fun `wifi finds Wi-Fi`() {
        val wifi = SearchIndex(apps, emptyList(), emptyList(), contactsAllowed = true)
            .results("wifi", now) { 0.0 }.first() as SearchResult.Action
        assertEquals("Wi-Fi", wifi.label)
    }

    @Test fun `people are found by name and by what to do with them`() {
        assertEquals(listOf("CALL Karthik Raja", "CALL Ravi Karthik"), rows("call karthik").take(2))
        assertEquals("MESSAGE Karthik Raja", rows("text karthik").first())
        assertEquals("CALL Amma", rows("amma").first())
        // A contact whose own name starts with "call" is there once.
        assertEquals(1, rows("call taxi", contacts = listOf(contact(4, "Call Taxi"))).count { it == "CALL Call Taxi" })
    }

    @Test fun `contacts are asked for only when someone is looked for and nothing else fits`() {
        assertEquals("allow", rows("call amma", allowed = false).first())
        // For a bare name it's an offer after the rest: Return doesn't ask for it.
        assertEquals(listOf("web", "store", "allow"), rows("karthik", allowed = false))
        assertTrue("allow" !in rows("maps", allowed = false))
        assertTrue("allow" !in rows("4x 6y", allowed = false))
        assertTrue("allow" !in rows("karthik"))
    }

    @Test fun `the web only when nothing matches well, the store when no app does`() {
        assertEquals(listOf("web", "store"), rows("spotify"))
        assertEquals(listOf("Wi-Fi", "store"), rows("wifi"))
        assertTrue(rows("maps").none { it == "web" || it == "store" })
    }

    @Test fun `it doesn't say nothing matches before everything is read`() {
        assertEquals(emptyList<String>(), rows("spotify", complete = false))
    }

    @Test fun `a settings page is found, and a built-in action takes its place where both would`() {
        assertEquals("Display", rows("display").first())
        assertEquals("Battery", rows("battery").first())
        assertEquals(1, rows("bluetooth").count { it == "Bluetooth" })
        for (page in listOf("sound", "storage", "apps", "notifications", "location", "date")) assertTrue(page, rows(page).first().startsWith(page, ignoreCase = true))
    }

    @Test fun `what is started says all of it`() {
        val alarm = (parseAsk("alarm 6.45 pm", now) as Ask.Alarm).intent()
        assertEquals(AlarmClock.ACTION_SET_ALARM, alarm.action)
        assertEquals(18 to 45, alarm.getIntExtra(AlarmClock.EXTRA_HOUR, -1) to alarm.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
        assertTrue(alarm.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false))
        val timer = Ask.Timer(Duration.ofSeconds(90)).intent()
        assertEquals(90, timer.getIntExtra(AlarmClock.EXTRA_LENGTH, -1))
        assertEquals("tel:%2B91%2098765", Reach.CALL.intent("+91 98765").dataString)
        assertEquals(Intent.ACTION_DIAL, Reach.CALL.intent("1").action)
        assertEquals("smsto" to Intent.ACTION_SENDTO, Reach.MESSAGE.intent("1").let { it.data?.scheme to it.action })
        assertEquals("a & b", SearchResult.Web("a & b").intent().getStringExtra(SearchManager.QUERY))
        assertEquals("a & b", SearchResult.Store("a & b").intent().data?.getQueryParameter("q"))
    }
}
