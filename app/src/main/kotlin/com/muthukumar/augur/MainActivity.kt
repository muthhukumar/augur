package com.muthukumar.augur

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.feature.onboarding.OnboardingFlow
import com.muthukumar.augur.feature.onboarding.OnboardingViewModel
import com.muthukumar.augur.feature.settings.SettingsPage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Augur's icon in other launchers: sets it up the first time, and opens its settings from then on. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val onboarding: OnboardingViewModel by viewModels()
    @Inject lateinit var settings: SettingsStore
    private var settingUp by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            if (settings.data.first().onboarded) leaveFor(SettingsActivity.intent(this@MainActivity, SettingsPage.Hub)) else settingUp = true
        }
        setContent {
            AugurTheme {
                if (settingUp) OnboardingFlow(onboarding, onDone = { leaveFor(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
            }
        }
    }

    private fun leaveFor(next: Intent) {
        startActivity(next)
        finish()
    }
}
