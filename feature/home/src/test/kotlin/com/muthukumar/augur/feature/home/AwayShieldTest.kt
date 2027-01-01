package com.muthukumar.augur.feature.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.data.AwayForm
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.core.design.rememberAugurHaptics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class AwayShieldTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `hidden home cannot be touched around the cat, but the bubble and wallpaper still work`() {
        lateinit var aside: Aside
        var appTaps = 0
        var pageTaps = 0
        var opened = 0
        val bubble = with(compose.density) { Offset(330.dp.toPx(), 700.dp.toPx()) }
        compose.setContent {
            AugurTheme {
                aside = rememberAside(rememberAugurHaptics(), AwayForm.CAT, away = false) { }
                aside.place = bubble
                CompositionLocalProvider(LocalAside provides aside) {
                    Box(Modifier.fillMaxSize().testTag("page").pointerInput(Unit) { detectTapGestures { pageTaps++ } }) {
                        HomeStack(
                            zones = HomeZone.entries, searchOnTop = false, top = 0, moving = false, measured = remember { HomeMeasure() },
                            modifier = Modifier.fillMaxSize().homeHidden(!aside.isWhole), gone = { aside.isGone },
                            now = {},
                        ) { zone ->
                            Box(Modifier.fillMaxWidth().height(60.dp).gathered().testTag(zone.name).pointerInput(zone) { detectTapGestures { appTaps++ } })
                        }
                        HomeShield(active = !aside.isWhole)
                        PutAway(aside, emptySet(), { opened++ }, {})
                    }
                }
            }
        }
        compose.runOnIdle { aside.follow(1f) }
        compose.waitForIdle()
        assertTrue("still held by the pinch, so home would still be laid out", !aside.isGone)
        compose.onNodeWithTag("ROW").assertDoesNotExist()
        val around = with(compose.density) { Offset(bubble.x + 50.dp.toPx(), bubble.y) }
        compose.onNodeWithTag("page").performTouchInput { click(around) }
        compose.waitForIdle()
        assertEquals("no hidden app under the finger", 0, appTaps)
        assertEquals("the wallpaper still feels a tap", 1, pageTaps)
        compose.onNodeWithTag("away").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals("the bubble still opens home", 1, opened)

        compose.runOnIdle { aside.letGo(); aside.settle(away = false) }
        compose.waitForIdle()
        compose.onNodeWithTag("ROW").assertExists()
        compose.onNodeWithTag("page").performTouchInput { click(around) }
        compose.waitForIdle()
        assertEquals("once home is whole again its apps feel taps", 1, appTaps)
    }
}
