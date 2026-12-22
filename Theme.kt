package com.recall.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.recall.app.data.ThemeMode

@Composable
fun RecallTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = when (mode) {
        ThemeMode.LIGHT -> dynamicLightColorScheme(context)
        ThemeMode.DARK -> dynamicDarkColorScheme(context)
        ThemeMode.AMOLED -> dynamicDarkColorScheme(context).copy(
            background = Color.Black,
            surface = Color.Black
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.background.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = mode == ThemeMode.LIGHT
            controller.isAppearanceLightNavigationBars = mode == ThemeMode.LIGHT
        }
    }

    MaterialTheme(colorScheme = colors, content = content)
}
