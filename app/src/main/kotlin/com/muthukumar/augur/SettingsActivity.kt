package com.muthukumar.augur

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.feature.settings.SettingsPage
import com.muthukumar.augur.feature.settings.SettingsScreen
import com.muthukumar.augur.feature.settings.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint

/** Settings, on the page home asked for. */
@AndroidEntryPoint
class SettingsActivity : ComponentActivity() {
    private val vm: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val start = SettingsPage.entries.firstOrNull { it.name == intent.getStringExtra(PAGE) } ?: SettingsPage.Hub
        setContent { AugurTheme { SettingsScreen(vm, start = start, onClose = ::finish) } }
    }

    companion object {
        private const val PAGE = "page"
        fun intent(from: Context, page: SettingsPage): Intent = Intent(from, SettingsActivity::class.java).putExtra(PAGE, page.name)
    }
}
