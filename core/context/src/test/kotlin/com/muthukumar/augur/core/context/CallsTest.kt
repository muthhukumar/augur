package com.muthukumar.augur.core.context

import android.provider.CallLog
import com.muthukumar.augur.engine.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class CallsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 27)
    private fun at(day: LocalDate, hour: Int, minute: Int = 0) =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun friend(key: String, name: String, vararg numbers: String) =
        Friend(key, name, numbers.toList(), photo = null)

    @Test fun `phoneTail compares the last nine digits and keeps shorter numbers whole`() {
        assertEquals("876543210", phoneTail("+91 98765-43210"))
        assertEquals("876543210", phoneTail("09876543210"))
        assertEquals("876543210", phoneTail("9876543210"))
        assertEquals("12345", phoneTail("12-345"))
        assertEquals("", phoneTail("Private"))
    }

    @Test fun `friendsOf puts super-primary then primary first and drops duplicate tails`() {
        val rows = listOf(
            PhoneRow("k1", "Amma", "+91 11111 11111", null, superPrimary = false, primary = false),
            PhoneRow("k1", "Amma", "+91 22222 22222", "content://photo/1", superPrimary = false, primary = true),
            PhoneRow("k1", "Amma", "+91 33333 33333", null, superPrimary = true, primary = false),
            PhoneRow("k1", "Amma", "03333333333", null, superPrimary = false, primary = false),
            PhoneRow("k2", "Appa", "   ", null, superPrimary = false, primary = false),
        )
        val friends = friendsOf(rows)
        assertEquals(1, friends.size)
        assertEquals(listOf("+91 33333 33333", "+91 22222 22222", "+91 11111 11111"), friends.single().numbers)
        assertEquals("content://photo/1", friends.single().photo.toString())
    }

    @Test fun `matchCalls matches across formats, maps rejected and ignores unknown types`() {
        val people = listOf(
            friend("amma", "Amma", "+91 98765 43210", "044 2345 6789"),
            friend("appa", "Appa", "12345"),
        )
        val raw = listOf(
            RawCall("09876543210", 10L, CallLog.Calls.INCOMING_TYPE),
            RawCall("+914423456789", 20L, CallLog.Calls.OUTGOING_TYPE),
            RawCall("9876543210", 30L, CallLog.Calls.MISSED_TYPE),
            RawCall("12345", 40L, CallLog.Calls.REJECTED_TYPE),
            RawCall("9876543210", 50L, CallLog.Calls.BLOCKED_TYPE),
            RawCall("9999999999", 60L, CallLog.Calls.INCOMING_TYPE),
            RawCall("Unknown", 70L, CallLog.Calls.MISSED_TYPE),
        )
        assertEquals(
            listOf(
                Call("amma", 10L, out = false, missed = false),
                Call("amma", 20L, out = true, missed = false),
                Call("amma", 30L, out = false, missed = true),
                Call("appa", 40L, out = false, missed = true),
            ),
            matchCalls(raw, people),
        )
    }

    @Test fun `rankFriends ranks chosen people by calling habits and unanswered missed calls`() {
        val amma = friend("amma", "Amma", "+91 98765 43210")
        val appa = friend("appa", "Appa", "+91 91234 56789")
        val raw = (1L..4L).map { RawCall("09876543210", at(today.minusDays(it), 21, 0), CallLog.Calls.INCOMING_TYPE) } +
            RawCall("09123456789", at(today, 20, 0), CallLog.Calls.MISSED_TYPE)
        val ranked = rankFriends(listOf(amma, appa), raw, at(today, 21, 0), zone)
        assertEquals(listOf("appa", "amma"), ranked.map { it.friend.key })
        assertEquals(at(today, 20, 0), ranked[0].missedTs)
        assertFalse(ranked[0].due)
        assertTrue(ranked[1].due)
        assertNull(ranked[1].missedTs)
    }

    @Test fun `oftenFriends returns up to eight most called people in the last 56 days`() {
        val now = at(today, 12, 0)
        val people = (1..10).map { i -> friend("k$i", "P$i", "900000000$i") }
        val raw = buildList {
            for (i in 1..10) repeat(i) { add(RawCall("900000000$i", now - 24L * 60 * 60 * 1000, CallLog.Calls.OUTGOING_TYPE)) }
            repeat(50) { add(RawCall("9000000001", now - 60L * 24 * 60 * 60 * 1000, CallLog.Calls.INCOMING_TYPE)) }
        }
        val often = oftenFriends(people, raw, now)
        assertEquals(listOf("k10", "k9", "k8", "k7", "k6", "k5", "k4", "k3"), often.map { it.key })
    }
}
