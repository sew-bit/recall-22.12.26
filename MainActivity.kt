package com.recall.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.recall.app.data.ThemeMode
import com.recall.app.ui.RecallNavHost
import com.recall.app.ui.theme.RecallTheme

class MainActivity : ComponentActivity() {

    private var openExportRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ignore the extra on rotation and on relaunch from Recents.
        openExportRequested = savedInstanceState == null && wantsExport(intent)

        val repository = (application as RecallApp).repository

        setContent {
            val themeFlow = remember { repository.observeTheme() }
            val themeMode by themeFlow.collectAsState(initial = ThemeMode.DARK)

            RecallTheme(mode = themeMode) {
                RecallNavHost(
                    repository = repository,
                    openExportRequested = openExportRequested,
                    onOpenExportConsumed = { openExportRequested = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (wantsExport(intent)) openExportRequested = true
    }

    private fun wantsExport(intent: Intent): Boolean =
        intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 &&
            intent.getBooleanExtra(EXTRA_OPEN_EXPORT, false)

    companion object {
        const val EXTRA_OPEN_EXPORT = "open_export"
    }
}
