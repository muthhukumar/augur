package com.muthukumar.augur.feature.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dev.tint.TintTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SiftTest {
    @get:Rule val rule = createComposeRule()

    /** Typing fast, a result can return in the very frame its leaving ends. */
    @Test fun `a result that goes and comes back is there, whenever that happens`() {
        val alarm = listOf(SearchResult.Web("alarm 7"))
        val draft = listOf(SearchResult.Store("alarm 7:"))
        var results by mutableStateOf<List<SearchResult>?>(alarm)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TintTheme {
                Box(Modifier.size(360.dp, 500.dp)) {
                    Sift(
                        "alarm", results, false, listOf(app("Maps")), emptyList(), emptyMap(), emptyMap(), null, 0L, SearchIcons({ _, _ -> null }, { _, _ -> null }, { null }), null, Bounds(),
                        remember { SiftTouch({ _, _ -> }, { _, _ -> }, {}, { _, _ -> }, { _, _ -> }, { _, _ -> }) },
                    )
                }
            }
        }
        fun show(what: List<SearchResult>, frames: Int) {
            rule.runOnUiThread { results = what; Snapshot.sendApplyNotifications() }
            repeat(frames) { rule.mainClock.advanceTimeByFrame() }
        }
        for (frames in 1..60) {
            show(alarm, 60)
            show(draft, frames)
            show(alarm, 60)
            rule.onNodeWithText("On the web").assertIsDisplayed()
        }
    }
}
