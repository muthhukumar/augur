package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

class RankerTest {
    /** Half an hour off the full hour: local times must not be read from UTC minutes. */
    private val zone = ZoneId.of("Asia/Kolkata")

    /** 2026-11-02 is a Monday. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 11, 2, hour, minute).plusDays(day.toLong()).atZone(zone).toInstant().toEpochMilli()

    private fun ctx(ts: Long, prev: String? = null, place: Long? = null) =
        Ctx(ts, HourOfWeek.of(ts, zone), HourOfWeek.isWeekend(ts, zone), place, "STILL", false, false, prev)

    private var nextId = 1L
    private fun use(ts: Long, app: String, session: Long = ts, place: Long? = null, home: Boolean = true) =
        Use(nextId++, ts, app, app.substringBefore('/'), session, place, home)

    private fun log(vararg uses: Use) = UsageLog(zone).apply { uses.forEach(::add) }
    private fun Ranker.order(c: Ctx, apps: List<String>, model: RankerModel? = RankerModel.SHIPPED) =
        rank(c, apps.map { Cand(it.substringBefore('/'), it.substringAfter('/', "").ifEmpty { null }) }, model).map { it.cand.key }

    // ---------------------------------------------------------------- the log

    @Test
    fun `launches that arrive late end up as if they had come in order`() {
        val session = 7L
        val uses = listOf(
            use(at(0, 9, 0), "mail", session), use(at(0, 9, 1), "maps", session),
            use(at(0, 9, 2), "chat", session), use(at(0, 9, 30), "bank", session = 8), use(at(0, 9, 31), "mail", session = 8),
        )
        val inOrder = log(*uses.toTypedArray())
        repeat(20) { seed ->
            val late = log(*uses.shuffled(Random(seed)).toTypedArray())
            for (i in uses.indices) assertEquals(inOrder.prevPkg(i), late.prevPkg(i), "seed $seed, launch $i")
        }
        assertEquals(listOf(null, "mail", "maps", null, "bank"), uses.indices.map { inOrder.prevPkg(it) })
    }

    @Test
    fun `the log grows past its first size`() {
        val log = UsageLog(zone)
        repeat(5_000) { log.add(use(at(0, 0) + it * 60_000L, "app${it % 40}")) }
        assertEquals(5_000, log.size)
        assertEquals(5_000, log.before(Long.MAX_VALUE))
        assertEquals(1_234, log.before(at(0, 0) + 1_234 * 60_000L))
    }

    // ---------------------------------------------------------------- the signals

    @Test
    fun `an app you open at night comes first at night and not at noon`() {
        val log = UsageLog(zone)
        for (d in 0 until 21) {
            log.add(use(at(d, 23, 5), "clock"))
            for (h in listOf(9, 11, 13, 16)) { log.add(use(at(d, h), "mail")); log.add(use(at(d, h, 20), "chat")) }
        }
        val r = Ranker(log)
        val apps = listOf("clock", "mail", "chat")
        // With learned weights the hour decides; the shipped ones lean more on habit.
        val model = RankerModel(RankerModel.SHIPPED.weights.copyOf().also { it[Signal.TIME.ordinal] = 1.5 })
        assertEquals("clock", r.order(ctx(at(21, 23)), apps, model).first())
        assertEquals("clock", r.order(ctx(at(21, 12)), apps, model).last())
        val why = r.rank(ctx(at(21, 23)), apps.map { Cand(it) }, model).first().reason!!
        assertEquals("Weekdays around 23:00 · 15 of your 21 opens", why.render({ it }, { null }))
    }

    @Test
    fun `the reason says what is special about now, not that you use the app a lot`() {
        val log = UsageLog(zone)
        for (d in 0 until 21) {
            log.add(use(at(d, 19), "pay"))
            repeat(6) { log.add(use(at(d, 8 + it * 2), "mail")) }
            log.add(use(at(d, 12), "maps"))
        }
        val apps = listOf("pay", "mail", "maps").map { Cand(it) }
        fun why(hour: Int) = Ranker(log).rank(ctx(at(21, hour)), apps, RankerModel.SHIPPED).associate { it.cand.key to it.reason?.render({ k -> k }, { null }) }
        assertEquals("Weekdays around 19:00 · 15 of your 21 opens", why(19)["pay"])
        assertEquals("One of your most-opened apps lately", why(19)["mail"])
    }

    @Test
    fun `weekday and weekend hours are learned apart, in local time`() {
        val log = UsageLog(zone)
        // 00:15 on Saturdays in India is still Friday in UTC.
        for (w in 0 until 4) log.add(use(at(w * 7 + 5, 0, 15), "game"))
        for (d in 0 until 28) log.add(use(at(d, 12), "mail"))
        val x = DoubleArray(Signal.entries.size)
        Moment(log, at(28 + 5, 0, 15), null, null).signals("game", x)
        val saturday = x[Signal.TIME.ordinal]
        Moment(log, at(28 + 4, 0, 15), null, null).signals("game", x) // Friday
        assertTrue(saturday > 0.5 && x[Signal.TIME.ordinal] <= 0.0, "Saturday $saturday, Friday ${x[Signal.TIME.ordinal]}")
    }

    @Test
    fun `a place lifts the app you use there`() {
        val log = UsageLog(zone)
        for (d in 0 until 14) {
            log.add(use(at(d, 19), "pay", place = 2))
            log.add(use(at(d, 19, 30), "video", place = 1))
            log.add(use(at(d, 20), "video", place = 1))
        }
        val r = Ranker(log)
        assertEquals("pay", r.order(ctx(at(14, 19), place = 2), listOf("pay", "video")).first())
        assertEquals("video", r.order(ctx(at(14, 19), place = 1), listOf("pay", "video")).first())
        val why = r.rank(ctx(at(14, 19), place = 2), listOf(Cand("pay"), Cand("video")), RankerModel(DoubleArray(Signal.entries.size).also { it[Signal.PLACE.ordinal] = 1.0 }))
        assertEquals("At Market · 14 of your 14 opens", why.first().reason!!.render({ it }, { if (it == 2L) "Market" else null }))
    }

    @Test
    fun `what usually follows an app comes up after it`() {
        val log = UsageLog(zone)
        for (d in 0 until 14) {
            log.add(use(at(d, 10), "maps", session = d.toLong()))
            log.add(use(at(d, 10, 1), "music", session = d.toLong()))
            log.add(use(at(d, 15), "news", session = 100L + d))
            log.add(use(at(d, 15, 1), "mail", session = 100L + d))
        }
        val r = Ranker(log)
        val apps = listOf("mail", "music", "news")
        assertEquals("music", r.order(ctx(at(14, 13), prev = "maps"), apps).first())
        assertEquals("mail", r.order(ctx(at(14, 13), prev = "news"), apps).first())
    }

    @Test
    fun `an app that only other apps open doesn't take a slot from one you open yourself`() {
        val log = UsageLog(zone)
        for (d in 0 until 14) {
            repeat(5) { log.add(use(at(d, 8 + it * 2), "picker", home = false)) } // opened from inside other apps, often
            repeat(2) { log.add(use(at(d, 9 + it * 3), "bank")) }
        }
        val r = Ranker(log)
        assertEquals("picker", r.order(ctx(at(14, 12)), listOf("bank", "picker"), model = null).first(), "by habit alone it did")
        assertEquals("bank", r.order(ctx(at(14, 12)), listOf("bank", "picker")).first())
    }

    @Test
    fun `a moment reads nothing from after it`() {
        val before = UsageLog(zone)
        val all = UsageLog(zone)
        val rnd = Random(3)
        val uses = List(400) { use(at(0, 0) + it * 47 * 60_000L, "app${rnd.nextInt(12)}", session = it / 3L, place = rnd.nextLong(3), home = rnd.nextBoolean()) }
        uses.forEach(all::add)
        uses.take(300).forEach(before::add)
        val now = uses[300].ts
        val a = DoubleArray(Signal.entries.size)
        val b = DoubleArray(Signal.entries.size)
        for (k in 0 until 12) {
            Moment(all, now, 1L, "app1").signals("app$k", a)
            Moment(before, now, 1L, "app1").signals("app$k", b)
            assertTrue(a.contentEquals(b), "app$k: ${a.toList()} vs ${b.toList()}")
        }
    }

    @Test
    fun `usage from before the log counts until the app has a launch of its own`() {
        val log = UsageLog(zone)
        log.seed("maps", 10.0, at(0, 9))
        val r = Ranker(log)
        assertEquals(listOf("maps", "x"), r.order(ctx(at(1, 9)), listOf("x", "maps")))
        val x = DoubleArray(Signal.entries.size)
        Moment(log, at(7, 9), null, null).signals("maps", x)
        assertEquals(Math.log(5.0 + 0.5), x[Signal.HABIT.ordinal], 1e-9) // a week later, half is left
        log.add(use(at(7, 10), "maps"))
        Moment(log, at(7, 10, 1), null, null).signals("maps", x)
        assertEquals(Math.log(1.0 + 0.5), x[Signal.HABIT.ordinal], 1e-3)
    }

    @Test
    fun `probabilities sum to 1, ties go to the smaller key, and an empty log ranks everything the same`() {
        val ranked = Ranker(UsageLog(zone)).rank(ctx(at(0, 9)), listOf(Cand("b"), Cand("a"), Cand("c")), RankerModel.SHIPPED)
        assertEquals(listOf("a", "b", "c"), ranked.map { it.cand.key })
        assertEquals(1.0, ranked.sumOf { it.p }, 1e-12)
        assertTrue(ranked.all { it.reason == null })
    }

    // ---------------------------------------------------------------- the model and its training

    @Test
    fun `a model round-trips, and one from another version is refused`() {
        val m = RankerModel(DoubleArray(Signal.entries.size) { it * 0.1 })
        assertTrue(RankerModel.decode(m.encode())!!.weights.contentEquals(m.weights))
        val old = java.io.ByteArrayOutputStream().also { java.io.DataOutputStream(it).apply { writeInt(1); writeDouble(0.0); writeInt(3) } }.toByteArray()
        assertNull(RankerModel.decode(old))
    }

    @Test
    fun `training finds the signal that decides, and without launches keeps what shipped`() {
        val rnd = Random(5)
        // The launched app is always the one with the highest TIME; everything else is noise.
        val choices = List(600) {
            val x = Array(6) { DoubleArray(Signal.entries.size) { rnd.nextDouble(-1.0, 1.0) } }
            Choice(x, x.indices.maxBy { x[it][Signal.TIME.ordinal] })
        }
        val m = RankerTrainer.train(choices)
        assertEquals(Signal.TIME.ordinal, m.weights.indices.maxBy { kotlin.math.abs(m.weights[it]) })
        assertTrue(m.weights[Signal.TIME.ordinal] > 3)
        assertTrue(m.weights.contentEquals(RankerTrainer.train(choices).weights), "same launches, same weights")
        assertTrue(RankerTrainer.train(emptyList()).weights.contentEquals(RankerModel.SHIPPED.weights))
        val few = RankerTrainer.train(choices.take(3))
        assertTrue(kotlin.math.abs(few.weights[Signal.HABIT.ordinal] - Signal.HABIT.weight) < 0.2, "three launches barely move it")
    }

    @Test
    fun `ranking 300 apps over 8 weeks of launches is fast enough for the first frame`() {
        val log = UsageLog(zone)
        val rnd = Random(42)
        var ts = at(0, 0)
        repeat(12_000) { ts += rnd.nextLong(60_000, 700_000); log.add(use(ts, "app${(rnd.nextDouble().let { it * it * it } * 300).toInt()}", session = it / 4L, place = rnd.nextLong(4))) }
        val cands = List(300) { Cand("app$it") }
        val r = Ranker(log)
        val q = ctx(ts + 60_000, prev = "app3", place = 1)
        repeat(50) { r.rank(q, cands, RankerModel.SHIPPED) }
        val start = System.nanoTime()
        repeat(50) { RowRanker(RowConfig(slots = 5)).rank(r.rank(q, cands, RankerModel.SHIPPED), Filters()) }
        val ms = (System.nanoTime() - start) / 1e6 / 50
        println("rank+row, 300 apps, 12,000 launches: %.2f ms (JVM, warm)".format(ms))
        assertTrue(ms < 8.0, "took $ms ms")
    }
}
