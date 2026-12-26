package com.muthukumar.augur.feature.settings

import com.muthukumar.augur.core.context.DayReady
import com.muthukumar.augur.core.context.LearnStep
import com.muthukumar.augur.core.context.WeekHour
import com.muthukumar.augur.core.data.ModelInfo
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.settings.RankerState
import com.muthukumar.augur.engine.Clue
import com.muthukumar.augur.eval.ReplayRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class LearnedTest {
    private val zone = ZoneId.of("UTC")
    private val at = { y: Int, m: Int, d: Int, h: Int -> LocalDateTime.of(y, m, d, h, 0).toInstant(ZoneOffset.UTC).toEpochMilli() }

    private fun result(
        rung: String,
        top4: Double,
        nEvents: Int = 148,
        start: Long = at(2025, 12, 28, 0),
        end: Long = at(2026, 1, 3, 12),
        runTs: Long = at(2026, 1, 4, 3),
    ) = ReplayResult(0, runTs, rung, "HOME", top1 = 30.0, top4 = top4, mrr = 0.5, nEvents = nEvents, windowStart = start, windowEnd = end)

    private fun ranker(habitOnly: Boolean = false) = RankerState.newBuilder().setHabitOnly(habitOnly).build()

    // ---------------------------------------------------------------- Ready.words

    @Test fun `ready shows plain counts when up to ten were wanted`() {
        assertEquals("7 of 10", Ready(7, 10).words)
        assertEquals("3 of 7", Ready(3, 7).words)
        assertEquals("0 of 0", Ready(0, 0).words)
        assertEquals("10 of 10", Ready(10, 10).words)
    }

    @Test fun `ready reads as tenths when more than ten were wanted`() {
        assertEquals("8 of 10", Ready(10, 12).words)
        assertEquals("1 of 10", Ready(1, 12).words)
        assertEquals("9 of 10", Ready(11, 12).words)
    }

    @Test fun `ready says all or none only when that is true`() {
        assertEquals("0 of 10", Ready(0, 25).words)
        assertEquals("10 of 10", Ready(25, 25).words)
        assertEquals("1 of 10", Ready(1, 100).words)
        assertEquals("9 of 10", Ready(99, 100).words)
    }

    @Test fun `ready sums the days and only the last seven for the week`() {
        val days = List(28) { DayReady(LocalDate.of(2025, 12, 1).plusDays(it.toLong()), ready = it, wanted = it + 1) }
        assertEquals(Ready(378, 406), days.total())
        assertEquals(Ready(168, 175), days.lastWeek())
        assertEquals(Ready(0, 0), emptyList<DayReady>().total())
        assertEquals(Ready(0, 0), emptyList<DayReady>().lastWeek())
    }

    // ---------------------------------------------------------------- clueShares

    @Test fun `clue shares are empty when nothing was measured`() {
        assertEquals(emptyList<ClueShare>(), clueShares(emptyMap()))
        assertEquals(emptyList<ClueShare>(), clueShares(Clue.entries.associateWith { 0.0 }))
    }

    @Test fun `clue shares are ordered biggest first and always add up to 100`() {
        val shares = clueShares(mapOf(Clue.HABIT to 4.0, Clue.BEFORE to 3.0, Clue.TIME to 2.0, Clue.PLACE to 1.0))
        assertEquals(listOf(Clue.HABIT, Clue.BEFORE, Clue.TIME, Clue.PLACE), shares.map { it.clue })
        assertEquals(listOf(40, 30, 20, 10), shares.map { it.percent })
        assertEquals(1f, shares.sumOf { it.share.toDouble() }.toFloat(), 1e-5f)
        assertEquals(0.4f, shares[0].share, 1e-5f)
    }

    @Test fun `rounding the shares up still adds up to 100`() {
        val even = clueShares(mapOf(Clue.HABIT to 1.0, Clue.BEFORE to 1.0, Clue.TIME to 1.0, Clue.PLACE to 1.0))
        assertEquals(100, even.sumOf { it.percent })
        assertEquals(listOf(25, 25, 25, 25), even.map { it.percent })
        assertEquals(1f, even.sumOf { it.share.toDouble() }.toFloat(), 1e-5f)

        val uneven = clueShares(mapOf(Clue.HABIT to 1.0, Clue.BEFORE to 1.0, Clue.TIME to 7.0))
        assertEquals(100, uneven.sumOf { it.percent })
        assertEquals(Clue.TIME, uneven.first().clue)
        assertEquals(78, uneven.first().percent)
        assertEquals(listOf(11, 11), uneven.drop(1).map { it.percent })
        assertEquals(1f, uneven.sumOf { it.share.toDouble() }.toFloat(), 1e-5f)
    }

    @Test fun `a clue with no share stays in the list at zero`() {
        val shares = clueShares(mapOf(Clue.HABIT to 2.0, Clue.BEFORE to 0.0))
        assertEquals(listOf(Clue.HABIT to 100, Clue.BEFORE to 0), shares.map { it.clue to it.percent })
        assertEquals(0f, shares[1].share, 0f)
    }

    // ---------------------------------------------------------------- hourDetail

    @Test fun `an hour with no opens says so even when an app led it`() {
        assertEquals("Nothing opened", hourDetail(WeekHour(0, "com.slack"), "Slack"))
        assertEquals("Nothing opened", hourDetail(WeekHour(0, null), null))
    }

    @Test fun `an hour with opens names the app only when it leads`() {
        assertEquals("1 open", hourDetail(WeekHour(1, "com.maps"), null))
        assertEquals("5 opens", hourDetail(WeekHour(5, null), null))
        assertEquals("Slack, 1 open", hourDetail(WeekHour(1, "com.slack"), "Slack"))
        assertEquals("1,000 opens, Slack the most", hourDetail(WeekHour(1000, "com.slack"), "Slack"))
        assertEquals("12 opens, Slack the most", hourDetail(WeekHour(12, "com.slack"), "Slack"))
    }

    // ---------------------------------------------------------------- checkWords

    @Test fun `no check yet says when the first one runs`() {
        val words = checkWords(ranker(), emptyList(), null, at(2026, 1, 4, 12), zone)
        assertEquals("Not checked yet", words.headline)
        assertEquals("Once a week, while the phone charges and rests, Augur learns from your launches and checks itself.", words.detail)
        assertEquals("Nothing learned on this phone yet. Until then Augur uses what it came with.", words.trained)
        assertTrue(words.bars.isEmpty())
    }

    @Test fun `a check with nothing to check says so`() {
        val words = checkWords(ranker(), listOf(result(ReplayRun.LEARNED, 0.0, nEvents = 0)), null, at(2026, 1, 4, 12), zone)
        assertEquals("Nothing to check yet", words.headline)
        assertEquals("You didn't look for an app on home in the week before 3 January.", words.detail)
        assertTrue(words.bars.isEmpty())
    }

    @Test fun `too few launches decides nothing but still shows the bars`() {
        val run = listOf(
            result(ReplayRun.LEARNED, 62.4, nEvents = 42),
            result(ReplayRun.HABIT, 50.6, nEvents = 42),
            result(ReplayRun.SHIPPED, 43.6, nEvents = 42),
        )
        val words = checkWords(ranker(), run, ModelInfo(1, at(2026, 1, 2, 4), replayTop4 = null, examples = 1), at(2026, 1, 4, 12), zone)
        assertEquals("Too few launches to compare", words.headline)
        assertEquals("Checked on 42 launches, 28 December to 3 January. A fair comparison takes 100, so nothing was decided from it.", words.detail)
        assertEquals("Learned from 1 launch on 2 January.", words.trained)
        assertEquals(
            listOf(CheckBar("What it learned here", 62, inUse = true), CheckBar("What it came with", 44, inUse = false), CheckBar("Habit alone", 51, inUse = false)),
            words.bars,
        )
    }

    @Test fun `a full check compares what it learned with habit`() {
        val run = listOf(
            result(ReplayRun.LEARNED, 62.6),
            result(ReplayRun.HABIT, 50.6),
            result(ReplayRun.SHIPPED, 43.6),
        )
        val words = checkWords(ranker(), run, ModelInfo(3, at(2026, 1, 2, 4), replayTop4 = 62.6, examples = 1483), at(2026, 1, 4, 12), zone)
        assertEquals("Last week 63 of every 100 apps would have been ready. By habit alone it would have been 51.", words.headline)
        assertEquals("Checked on 148 launches, 28 December to 3 January.", words.detail)
        assertEquals("Learned from 1,483 launches on 2 January.", words.trained)
        assertEquals(listOf("What it learned here", "What it came with", "Habit alone"), words.bars.map { it.name })
        assertTrue(words.bars[0].inUse)
        assertFalse(words.bars[1].inUse)
        assertFalse(words.bars[2].inUse)
    }

    @Test fun `a tie with habit is said as a tie`() {
        val run = listOf(result(ReplayRun.LEARNED, 50.2), result(ReplayRun.HABIT, 50.4))
        val words = checkWords(ranker(), run, null, at(2026, 1, 4, 12), zone)
        assertEquals("Last week 50 of every 100 apps would have been ready. By habit alone it would have been the same.", words.headline)
        assertEquals(listOf("What it learned here", "Habit alone"), words.bars.map { it.name })
    }

    @Test fun `when habit did better it says so and marks habit in use`() {
        val run = listOf(result(ReplayRun.LEARNED, 40.0), result(ReplayRun.HABIT, 55.0), result(ReplayRun.SHIPPED, 43.0))
        val words = checkWords(ranker(habitOnly = true), run, null, at(2026, 1, 4, 12), zone)
        assertEquals(
            "Last week habit alone did better: 55 of every 100 apps ready, against 40. Habit picks the apps until the next check.",
            words.headline,
        )
        assertEquals(listOf(false, false, true), words.bars.map { it.inUse })
        assertEquals(listOf("What it learned here", "What it came with", "Habit alone"), words.bars.map { it.name })
    }

    @Test fun `an older check is dated instead of called last week`() {
        val old = result(ReplayRun.LEARNED, 60.0, start = at(2025, 12, 7, 0), end = at(2025, 12, 13, 12))
        val words = checkWords(ranker(), listOf(old, result(ReplayRun.HABIT, 50.0, start = at(2025, 12, 7, 0), end = at(2025, 12, 13, 12))), null, at(2026, 1, 4, 12), zone)
        assertEquals("In the week to 13 December 60 of every 100 apps would have been ready. By habit alone it would have been 50.", words.headline)
    }

    @Test fun `a check without a learned or habit bar is just called checked`() {
        val words = checkWords(ranker(), listOf(result(ReplayRun.SHIPPED, 43.0)), null, at(2026, 1, 4, 12), zone)
        assertEquals("Checked", words.headline)
        assertEquals(listOf(CheckBar("What it came with", 43, inUse = false)), words.bars)
    }

    // ---------------------------------------------------------------- doneWords

    @Test fun `learning with no launches says there was nothing to check`() {
        assertEquals(
            "Nothing to check yet" to "You didn't look for an app on home in the last 7 days.",
            doneWords(LearnStep.Done(learned = 0.0, habit = 0.0, launches = 0, habitOnly = false)),
        )
    }

    @Test fun `learning with too few launches still says it finished`() {
        assertEquals(
            "Done" to "Checked on 42 launches, too few to compare fairly.",
            doneWords(LearnStep.Done(learned = 62.0, habit = 50.0, launches = 42, habitOnly = false)),
        )
        assertEquals(
            "Done" to "Checked on 1 launch, too few to compare fairly.",
            doneWords(LearnStep.Done(learned = 0.0, habit = 0.0, launches = 1, habitOnly = false)),
        )
    }

    @Test fun `learning with enough launches gives the result over 100`() {
        assertEquals(
            "63 of every 100 ready" to "By habit alone: 51.",
            doneWords(LearnStep.Done(learned = 62.6, habit = 50.6, launches = 100, habitOnly = false)),
        )
        assertEquals(
            "40 of every 100 ready" to "By habit alone: 55. Habit picks the apps for now.",
            doneWords(LearnStep.Done(learned = 40.0, habit = 55.0, launches = 148, habitOnly = true)),
        )
    }
}
