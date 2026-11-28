package com.muthukumar.augur

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.feature.settings.SettingsScreen
import com.muthukumar.augur.feature.settings.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint

/** Settings, opened from home's context sheet. */
@AndroidEntryPoint
class SettingsActivity : ComponentActivity() {
    private val vm: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AugurTheme {
                SettingsScreen(vm, onClose = ::finish)
            }
        }
    }
}
