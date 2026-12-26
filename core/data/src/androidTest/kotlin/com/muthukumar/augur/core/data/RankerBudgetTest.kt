package com.muthukumar.augur.core.data

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Filters
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.Ranker
import com.muthukumar.augur.engine.RankerModel
import com.muthukumar.augur.engine.RowRanker
import com.muthukumar.augur.engine.UsageLog
import com.muthukumar.augur.engine.Use
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneOffset
import kotlin.random.Random

/**
 * Spec budget: scoring + ranking for 300 candidates in under 8 ms, on the device: home ranks the row
 * on the main thread as it is shown. The live row is also traced (`Augur.rank`, Macrobenchmark), but a
 * phone rarely has 300 apps, so this runs the same code over 300 synthetic candidates.
 */
@RunWith(AndroidJUnit4::class)
class RankerBudgetTest {
    @Test
    fun rank300CandidatesUnder8ms() {
        val zone = ZoneOffset.UTC
        val rnd = Random(42)
        val log = UsageLog(zone)
        val cands = List(300) { Cand("app.$it") }
        var ts = 1_795_000_000_000L
        var prev: String? = null
        // About 8 weeks of heavy use: 8 000 launches, skewed towards a few dozen apps, four to a session.
        repeat(8_000) { i ->
            ts += rnd.nextLong(60_000L, 1_100_000L)
            val pick = cands[minOf(299, (rnd.nextDouble().let { it * it * it } * 300).toInt())]
            log.add(Use(i.toLong(), ts, pick.key, pick.pkg, session = i / 4L, placeId = rnd.nextLong(4), fromHome = rnd.nextBoolean()))
            prev = pick.pkg
        }
        val now = ts + 60_000
        val ctx = Ctx(now, HourOfWeek.of(now, zone), false, 1L, "STILL", false, false, prev)
        val ranker = Ranker(log)
        val times = LongArray(200) {
            val start = System.nanoTime()
            RowRanker().rank(ranker.rank(ctx, cands, RankerModel.SHIPPED), Filters(), previous = listOf("app.1", "app.2", null, null))
            System.nanoTime() - start
        }
        val warm = times.drop(20).sorted()
        val median = warm[warm.size / 2] / 1e6
        val p95 = warm[(warm.size * 95) / 100] / 1e6
        Log.i("AugurBudget", "rank 300 candidates: median %.2f ms, p95 %.2f ms, first %.2f ms".format(median, p95, times[0] / 1e6))
        assertTrue("median %.2f ms".format(median), median < 8.0)
    }
}
