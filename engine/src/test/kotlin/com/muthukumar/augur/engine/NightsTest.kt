package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class NightsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 20)
    private fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    /** [nights] nights: the phone put away at [bed] (hours after midnight may be over 24) and taken up at [wake]. */
    private fun log(nights: Int, bed: (Int) -> Pair<Int, Int>, wake: (Int) -> Pair<Int, Int>): UsageLog {
        val log = UsageLog(zone)
        var id = 0L
        fun use(ts: Long) { id++; log.add(Use(id, ts, "app", "app", id, 1, true)) }
        for (n in 1..nights) {
            val evening = today.minusDays(n.toLong())
            for (h in 18..21) use(at(evening, h))
            bed(n).let { (h, m) -> use(at(evening.plusDays(if (h >= 24) 1 else 0), h % 24, m)) }
            wake(n).let { (h, m) -> use(at(evening.plusDays(1), h, m)); for (later in h + 1..13) use(at(evening.plusDays(1), later)) }
        }
        return log
    }

    @Test fun `the middle of his nights, across midnight`() {
        val log = log(9, bed = { if (it % 2 == 0) 23 to 50 else 24 to 10 }, wake = { 7 to it })
        assertEquals(UsualNight(bed = 10, wake = 7 * 60 + 5), Nights.usual(log, at(today, 16), zone))
    }

    @Test fun `one very late night doesn't move it`() {
        val log = log(9, bed = { if (it == 3) 27 to 0 else 23 to 30 }, wake = { 6 to 45 })
        assertEquals(UsualNight(bed = 23 * 60 + 30, wake = 6 * 60 + 45), Nights.usual(log, at(today, 16), zone))
    }

    @Test fun `four nights are not enough`() = assertNull(Nights.usual(log(4, { 23 to 0 }, { 7 to 0 }), at(today, 16), zone))

    @Test fun `clock times wrap at midnight`() {
        val night = UsualNight(23 * 60 + 30, 6 * 60 + 45)
        assertEquals(at(today.plusDays(1), 6, 45), night.wakeAfter(at(today, 23), zone))
        assertEquals(at(today, 6, 45), night.wakeAfter(at(today, 1), zone))
        assertEquals(-60, minutesPast(night.bed, at(today, 22, 30), zone))
        assertEquals(45, minutesPast(night.bed, at(today, 0, 15), zone))
    }
}
