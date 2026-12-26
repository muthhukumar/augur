package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType.ACTIVITY_PAUSED
import com.muthukumar.augur.core.data.UsageEventType.ACTIVITY_RESUMED
import com.muthukumar.augur.core.data.UsageEventType.SCREEN_NON_INTERACTIVE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class MomentsTest {
    private val zone = ZoneOffset.UTC
    private val min = 60_000L
    private val hour = 60 * min
    private val app = "com.example.maps"
    private val other = "com.example.chat"

    private fun ev(ts: Long, type: Int, pkg: String = app) = UsageEvent(0, ts, pkg, null, type, 0)
    private fun stay(pkg: String, from: Long, to: Long) = Stay(pkg, from, to)
    private fun at(hour: Int, minute: Int = 0, day: Int = 26) =
        LocalDateTime.of(2026, 12, day, hour, minute).toInstant(zone).toEpochMilli()

    private fun note(
        key: String,
        pkg: String,
        title: String?,
        postTs: Long,
        sinceTs: Long = postTs,
        person: Boolean = true,
        ongoing: OngoingKind? = null,
    ) = Note(key, pkg, title, "text", postTs, ongoing = ongoing, person = person, sinceTs = sinceTs)

    @Test fun `a long stay interrupted for twenty seconds by another app is still one`() {
        val events = listOf(
            ev(0, ACTIVITY_RESUMED),
            ev(10 * min, ACTIVITY_PAUSED),
            ev(10 * min, ACTIVITY_RESUMED, other),
            ev(10 * min + 20_000, ACTIVITY_PAUSED, other),
            ev(10 * min + 20_000, ACTIVITY_RESUMED),
            ev(30 * min, ACTIVITY_PAUSED),
        )
        assertEquals(
            listOf(stay(app, 0, 30 * min), stay(other, 10 * min, 10 * min + 20_000)),
            staysOf(events, setOf(app, other)),
        )
    }

    @Test fun `a long stay interrupted for twenty seconds by home is still one`() {
        val home = "com.example.home"
        val events = listOf(
            ev(0, ACTIVITY_RESUMED),
            ev(10 * min, ACTIVITY_PAUSED),
            ev(10 * min, ACTIVITY_RESUMED, home),
            ev(10 * min + 20_000, ACTIVITY_PAUSED, home),
            ev(10 * min + 20_000, ACTIVITY_RESUMED),
            ev(30 * min, ACTIVITY_PAUSED),
        )
        assertEquals(listOf(stay(app, 0, 30 * min)), staysOf(events, setOf(app)))
    }

    @Test fun `screen off for an hour ends a stay`() {
        val events = listOf(
            ev(0, ACTIVITY_RESUMED),
            ev(5 * min, SCREEN_NON_INTERACTIVE, "android"),
            ev(65 * min, ACTIVITY_RESUMED),
            ev(70 * min, ACTIVITY_PAUSED),
        )
        assertEquals(
            listOf(stay(app, 0, 5 * min), stay(app, 65 * min, 70 * min)),
            staysOf(events, setOf(app)),
        )
    }

    @Test fun `an app again within a minute is one stay, after a minute a new one`() {
        val merged = listOf(
            ev(0, ACTIVITY_RESUMED),
            ev(10 * min, ACTIVITY_PAUSED),
            ev(11 * min, ACTIVITY_RESUMED),
            ev(12 * min, ACTIVITY_PAUSED),
        )
        assertEquals(listOf(stay(app, 0, 12 * min)), staysOf(merged, setOf(app)))
        val split = listOf(
            ev(0, ACTIVITY_RESUMED),
            ev(10 * min, ACTIVITY_PAUSED),
            ev(11 * min + 1, ACTIVITY_RESUMED),
            ev(12 * min, ACTIVITY_PAUSED),
        )
        assertEquals(listOf(stay(app, 0, 10 * min), stay(app, 11 * min + 1, 12 * min)), staysOf(split, setOf(app)))
    }

    @Test fun `back is null when nothing came before`() {
        val stays = listOf(stay(app, 0, 15 * min))
        assertNull(backBefore(15 * min + 5 * min, stays))
    }

    @Test fun `back is the app left before a long stay`() {
        val stays = listOf(stay(other, 0, 10 * min), stay(app, 20 * min, 35 * min))
        val back = backBefore(40 * min, stays)
        assertEquals(BackPair(stay(other, 0, 10 * min), stay(app, 20 * min, 35 * min)), back)
        assertEquals(10 * min, back!!.app.to)
    }

    @Test fun `back needs a long enough stay, close enough leave, and a minute in another app`() {
        assertNull("ended 30 minutes ago", backBefore(60 * min, listOf(stay(other, 0, 5 * min), stay(app, 15 * min, 30 * min))))
        assertNull("only 9 minutes", backBefore(15 * min, listOf(stay(other, 0, 5 * min), stay(app, 5 * min, 14 * min))))
        assertNull("before app for 59 seconds", backBefore(20 * min, listOf(stay(other, 0, 59_000), stay(app, min, 16 * min))))
        assertNull("before app left 31 minutes before start", backBefore(60 * min, listOf(stay(other, 0, 9 * min + 59_000), stay(app, 40 * min, 55 * min))))
    }

    @Test fun `justLeft includes 4 minutes 59 seconds and not 5 minutes`() {
        val now = 100 * min
        val recent = now - 4 * min - 59_000
        val old = now - 5 * min
        assertEquals(mapOf("recent" to recent), justLeftOf(now, listOf(stay("recent", 0, recent), stay("old", 0, old))))
    }

    @Test fun `justLeft keeps the latest leave of an app`() {
        val now = 100 * min
        val earlier = now - 4 * min
        val latest = now - min
        assertEquals(mapOf(app to latest), justLeftOf(now, listOf(stay(app, 0, earlier), stay(app, 0, latest))))
    }

    @Test fun `sleep is only late in the evening within 14 hours of the alarm`() {
        val nextMorning = at(6, 0, day = 27)
        assertEquals(Sleep(nextMorning), sleepAt(at(23, 0), nextMorning, zone))
        assertEquals(Sleep(at(6, 0)), sleepAt(at(3, 0), at(6, 0), zone))
        assertNull(sleepAt(at(4, 0), at(6, 0), zone))
        assertNull(sleepAt(at(21, 59), at(23, 0), zone))
        assertNull(sleepAt(at(23, 0), null, zone))
        assertNull(sleepAt(at(23, 0), at(23, 0) + 14 * hour + 1, zone))
        assertNull(sleepAt(at(23, 0), at(23, 0) - 1, zone))
        assertEquals(Sleep(at(23, 0) + 14 * hour), sleepAt(at(23, 0), at(23, 0) + 14 * hour, zone))
    }

    @Test fun `power shows Android's estimate on battery only within five hours`() {
        val now = 100 * hour
        assertEquals(Power(30, false, now + 4 * hour), powerAt(now, 30, false, 4 * hour, null))
        assertEquals(Power(30, false, now + 5 * hour), powerAt(now, 30, false, 5 * hour, null))
        assertNull(powerAt(now, 30, false, 5 * hour + 1, null))
        assertNull(powerAt(now, 30, false, null, null))
        assertNull(powerAt(now, 30, false, 0, null))
    }

    @Test fun `charging power uses Android's charge time and hides when full`() {
        val now = 100 * hour
        assertEquals(Power(40, true, now + hour), powerAt(now, 40, true, null, hour))
        assertNull(powerAt(now, 100, true, null, hour))
        assertNull(powerAt(now, 40, true, null, -1))
        assertNull(powerAt(now, 40, true, null, 0))
    }

    @Test fun `pay is only from 19_30 up to 20_30`() {
        assertNull(payStart(at(19, 29), zone))
        assertEquals(at(19, 30), payStart(at(19, 30), zone))
        assertEquals(at(19, 30), payStart(at(20, 29), zone))
        assertNull(payStart(at(20, 30), zone))
    }

    @Test fun `scan shortcut is one whose id or label says scan or qr`() {
        assertTrue(looksLikeScan("scan_and_pay", "Pay"))
        assertTrue(looksLikeScan("pay", "Scan & pay"))
        assertTrue(looksLikeScan("pay_qr", "Pay"))
        assertTrue(looksLikeScan("pay", "QR scanner"))
        assertFalse(looksLikeScan("send_money", "Send money"))
    }

    @Test fun `a note updated by a new message keeps the first sinceTs`() {
        val first = note("k", "com.whatsapp", "Amma", 100, sinceTs = 90)
        val updated = note("k", "com.whatsapp", "Amma", 200, sinceTs = 200)
        assertEquals(90L, updated.keepingSince(first).sinceTs)
        assertEquals(200L, updated.keepingSince(null).sinceTs)
    }

    @Test fun `two messages from one person are one waiter with the oldest wait and newest note`() {
        val first = note("k1", "com.whatsapp", "Amma", 100, sinceTs = 100)
        val second = note("k2", "com.whatsapp", "Amma", 200, sinceTs = 150)
        assertEquals(listOf(Waiter("com.whatsapp/Amma", "Amma", 100, second)), waitersOf(listOf(first, second)))
    }

    @Test fun `the count in a title is not part of the name`() {
        val notes = listOf(
            note("a", "com.whatsapp", "Amma (3 messages)", 10),
            note("b", "com.whatsapp", "Karthik: 2 new messages", 20),
        )
        assertEquals(listOf("Amma", "Karthik"), waitersOf(notes).map { it.name })
    }

    @Test fun `a group chat is one waiter under its name without the count`() {
        val first = note("g1", "com.whatsapp", "Family (4 messages)", 10)
        val second = note("g2", "com.whatsapp", "Family (4 messages)", 20)
        assertEquals(listOf(Waiter("com.whatsapp/Family", "Family", 10, second)), waitersOf(listOf(first, second)))
    }

    @Test fun `only conversation notes that wait count, longest first`() {
        val notes = listOf(
            note("a", "com.whatsapp", "Amma", 300, sinceTs = 300),
            note("b", "com.teams", "Karthik", 200, sinceTs = 100),
            note("c", "com.whatsapp", "Standup", 100, person = false),
            note("d", "com.whatsapp", "Playing", 50, ongoing = OngoingKind.MEDIA),
        )
        assertEquals(
            listOf("com.teams/Karthik", "com.whatsapp/Amma"),
            waitersOf(notes).map { it.key },
        )
    }

    @Test fun `same name in another app is another waiter, and a note waits since it was posted by default`() {
        val notes = listOf(
            note("a", "com.whatsapp", "Amma", 100),
            note("b", "com.telegram", "Amma", 200),
            note("c", "com.sms", "Amma", 300),
        )
        assertEquals(setOf("com.whatsapp/Amma", "com.telegram/Amma", "com.sms/Amma"), waitersOf(notes).map { it.key }.toSet())
        assertEquals(300L, Note("c", "com.sms", "Amma", null, 300).sinceTs)
    }
}
