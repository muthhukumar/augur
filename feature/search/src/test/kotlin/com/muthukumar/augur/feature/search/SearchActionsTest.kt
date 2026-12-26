package com.muthukumar.augur.feature.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.ZonedDateTime
import java.util.Locale

class SearchActionsTest {
    private val evening = ZonedDateTime.parse("2026-12-26T21:40:30+05:30[Asia/Kolkata]")
    private val morning = ZonedDateTime.parse("2026-12-26T10:00:00+05:30[Asia/Kolkata]")

    private fun alarm(text: String, now: ZonedDateTime = evening) = (parseAsk(text, now) as? Ask.Alarm)?.let { "${it.time()}, in ${it.wait.words()}" }
    private fun timer(text: String) = (parseAsk(text, evening) as? Ask.Timer)?.length?.seconds
    private fun sum(text: String) = (parseAsk(text, evening) as? Ask.Sum)?.value?.toPlainString()

    @Test fun `an alarm is the next time the clock shows it`() {
        assertEquals("Tomorrow 07:00, in 9 h 20 min", alarm("alarm 7"))
        assertEquals("Today 19:00, in 9 h", alarm("alarm 7", morning))
        assertEquals("Tomorrow 07:30, in 9 h 50 min", alarm("alarm 7:30"))
        assertEquals("Tomorrow 18:45, in 21 h 5 min", alarm("alarm 6.45 pm"))
        assertEquals("Tomorrow 07:00, in 9 h 20 min", alarm("Wake me at 7"))
        assertEquals("Tomorrow 07:00, in 21 h", alarm("wake me up at 7am", morning))
        assertEquals("Tomorrow 00:00, in 2 h 20 min", alarm("alarm 12"))
        assertEquals("Tomorrow 12:00, in 14 h 20 min", alarm("alarm 12 pm"))
        assertEquals("Today 22:15, in 35 min", alarm("set an alarm for 22:15"))
        assertEquals("Tomorrow 07:00, in 9 h 20 min", alarm("7 am alarm"))
    }

    @Test fun `an alarm still being typed is not taken as a finished time`() {
        assertEquals(Ask.AlarmDraft(7, "3"), parseAsk("alarm 7:3", evening))
        assertEquals(Ask.AlarmDraft(7, ""), parseAsk("alarm 7:", evening))
        assertEquals(Ask.AlarmDraft(19, "3", 'p'), parseAsk("alarm 7:3 pm", evening))
        // The finished text would be 7:30–7:39, never 7:03; and 7:7x doesn't exist.
        assertNull(parseAsk("alarm 7:7", evening))
        assertEquals("07:3_", (parseAsk("alarm 7:3", evening) as Ask.AlarmDraft).time())
        assertEquals("One more digit for the minutes", (parseAsk("alarm 7:3", evening) as Ask.AlarmDraft).missing)
        assertEquals("07:__", (parseAsk("alarm 7:", evening) as Ask.AlarmDraft).time())
        assertEquals("Type the minutes (two digits)", (parseAsk("alarm 7:", evening) as Ask.AlarmDraft).missing)
    }

    @Test fun `an alarm at this very minute is the next one, not a day's wait or none`() {
        assertEquals("Tomorrow 21:40, in 24 h", alarm("alarm 21:40"))
        assertEquals("Tomorrow 09:40, in 12 h", alarm("alarm 9:40"))
    }

    @Test fun `a leading zero means the morning`() {
        assertEquals("Tomorrow 07:00, in 21 h", alarm("alarm 07", morning))
    }

    @Test fun `times that don't exist aren't alarms`() {
        for (text in listOf("alarm", "alarm 25", "alarm 7:75", "alarm 13 pm", "alarm clock", "7", "7:30")) assertNull(text, alarm(text))
    }

    @Test fun `a timer is minutes unless it says otherwise`() {
        assertEquals(600L, timer("timer 10"))
        assertEquals(600L, timer("10 min"))
        assertEquals(5400L, timer("timer 1h 30m"))
        assertEquals(5400L, timer("timer 1h 30"))
        assertEquals(90L, timer("90 sec"))
        assertEquals(90L, timer("timer 90s"))
        assertEquals(600L, timer("set a timer for 10 minutes"))
        assertEquals(600L, timer("10 minute timer"))
        assertEquals(3600L, timer("1 hour"))
        assertEquals(3723L, timer("1h 2m 3s"))
        for (text in listOf("timer", "timer 0", "10", "10 m", "timer 30 hours", "timer 99999999999999999999", "minutes")) assertNull(text, timer(text))
    }

    @Test fun `sums follow the usual order`() {
        assertEquals("5400", sum("12*450"))
        assertEquals("3.5", sum("(3+4)/2"))
        assertEquals("14", sum("2+3*4"))
        assertEquals("-1", sum("2 - 3"))
        assertEquals("-10", sum("-5*2"))
        assertEquals("-10", sum("5 × -2"))
        assertEquals("1.75", sum("1.5 + .25"))
        assertEquals("5400", sum("12x450"))
        assertEquals("1", sum("1/3*3"))
        assertEquals("0.33333333", sum("1/3"))
        assertEquals("1234567890123457", sum("1234567890123456+1"))
    }

    @Test fun `a percentage is of what it is taken from`() {
        assertEquals("126", sum("15% of 840"))
        assertEquals("1416", sum("1,200 + 18%"))
        assertEquals("1080", sum("1200 - 10%"))
        assertEquals("20", sum("200 * 10%"))
        assertEquals("165", sum("100 + 50 + 10%"))
    }

    @Test fun `a sum still being typed gives what it comes to so far`() {
        assertEquals("5400", sum("12*450+"))
        assertEquals("7", sum("(3+4"))
        assertNull(sum("12*"))
    }

    @Test fun `what only looks like a sum isn't one`() {
        val not = listOf(
            "840", "-5", "15%", "12/11/2026", "2026-12-26", "12-11-26", "+91 98765 43210", "987-654-3210", "98765-43210",
            "5/0", "3 4", "1,2+3", "3 of 4", "2+two", "x", "()",
        )
        for (text in not) assertNull(text, evaluate(text))
    }

    @Test fun `a result is written with its thousands apart`() {
        assertEquals("1,234.5", written("1234.5".toBigDecimal(), Locale.US))
    }

    @Test fun `someone to call or write to`() {
        assertEquals(Ask.Person(Reach.CALL, "amma"), parseAsk("call amma", evening))
        assertEquals(Ask.Person(Reach.MESSAGE, "karthik"), parseAsk("text karthik", evening))
        assertEquals(Ask.Person(Reach.MESSAGE, "karthik"), parseAsk("message to karthik", evening))
        assertEquals(Ask.Number(Reach.CALL, "112"), parseAsk("call 112", evening))
        assertEquals(Ask.Number(Reach.MESSAGE, "98765 43210"), parseAsk("text 98765 43210", evening))
    }

    @Test fun `a typed phone number is one to call`() {
        for (text in listOf("+91 98765 43210", "9876543210", "(044) 2345 6789", "987-654-3210", "555-1234")) {
            assertEquals(text, Ask.Number(Reach.CALL, text), parseAsk(text, evening))
        }
        for (text in listOf("12/11/2026", "12-11-2026", "26 12 2026", "840", "20000-15000")) assertFalse(text, isPhoneNumber(text))
    }

    @Test fun `ordinary searches ask for nothing`() {
        for (text in listOf("7 eleven", "calculator", "timer", "12/11/2026", "call", "text", "maps", "messages", "  ", "12")) {
            assertNull(text, parseAsk(text, evening))
        }
    }

    @Test fun `names are a few letters`() {
        assertTrue(looksLikeName("amma") && looksLikeName("Karthik R") && looksLikeName("அம்மா"))
        assertFalse(looksLikeName("a") || looksLikeName("wifi 6") || looksLikeName("how do i boil an egg"))
    }

    @Test fun `lengths read like a person would say them`() {
        assertEquals("1 h 30 min", Duration.ofMinutes(90).words())
        assertEquals("1 min 30 s", Duration.ofSeconds(90).words())
    }
}
