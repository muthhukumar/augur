package com.muthukumar.augur.feature.settings

import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.muthukumar.augur.core.data.ModelInfo
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.RankerState
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.eval.ReplayRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** Settings → Intelligence says what ranks the row and shows the weekly check's own numbers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IntelligenceTest {
    @get:Rule val compose = createComposeRule()

    private val settings = AugurSettings.newBuilder()
        .setRanker(RankerState.newBuilder().setReason("Your app was ready 82% of the time, against 78% by habit alone").setCheckedTs(1))
        .setModeDetectionTs(1).setModeDetectionSummary("12 routines checked over the last 3 weeks; 0 qualify")
        .build()

    private fun result(label: String, onRow: Double, rest: Double?) =
        ReplayResult(0, 1_795_000_000_000, label, "HOME", 50.0, onRow, 0.6, 486, 1_794_400_000_000, 1_795_000_000_000, rest)

    private val run = listOf(result(ReplayRun.LEARNED, 81.7, 61.7), result(ReplayRun.HABIT, 77.6, null), result(ReplayRun.SHIPPED, 80.0, 60.0))

    @Test
    fun `the page says what ranks the row, with the numbers it was decided on`() {
        val st = intelligenceState(settings, run, ModelInfo(3, 1_794_900_000_000, 81.7, 1483), emptyList(), ZoneOffset.UTC)
        assertEquals("What Augur learned", st.rankedBy)
        assertEquals("Learned from 1,483 launches on 17 Nov.", st.trained)
        assertEquals(listOf(CheckRow("What Augur learned", "82%", "62%"), CheckRow("Habit alone", "78%", "–")), st.checks)
        assertFalse(st.modesOn)

        val lost = settings.toBuilder().setRanker(settings.ranker.toBuilder().setHabitOnly(true)).build()
        assertEquals("Habit alone", intelligenceState(lost, run, null, emptyList(), ZoneOffset.UTC).rankedBy)
    }

    @Test
    fun `before the first check there are no numbers to show`() {
        val st = intelligenceState(AugurSettings.getDefaultInstance(), emptyList(), null, emptyList(), ZoneOffset.UTC)
        assertTrue(st.header.startsWith("Not checked yet"))
        assertTrue(st.checks.isEmpty())
        assertTrue(st.trained.contains("ships with"))
    }

    @Test
    fun `steadiness moves in clean steps from what it is`() {
        val st = intelligenceState(settings.toBuilder().setRowStickiness(1.55).build(), run, null, emptyList(), ZoneOffset.UTC)
        val set = mutableListOf<Double>()
        compose.setContent {
            AugurTheme {
                // As in Settings: the page scrolls.
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    IntelligenceBody(st, onStickiness = { set += it })
                }
            }
        }
        compose.onNodeWithText("12 routines checked over the last 3 weeks; 0 qualify").performScrollTo()
        compose.onNodeWithContentDescription("Increase Steadiness").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Decrease Steadiness").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(1.6, 1.5), set) }
    }
}
