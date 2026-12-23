package com.recall.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val Black = Color(0xFF000000)
private val Sheet = Color(0xFF0A0A0C)
private val Hairline = Color(0xFF1C1C21)
private val Ink = Color(0xFFF5F5F7)
private val InkMuted = Color(0xFF8E8E98)
private val ControlEdge = Color(0xFF5E5E66) // outlines of controls need 3:1 on black
private val Danger = Color(0xFFFF8A80)
private val DangerContainer = Color(0xFF2A1110)

/** Chromatic accents. Each one marks a state; nothing decorative uses them. */
object RecallColors {
    val Overdue = Color(0xFFFFB067)
    val Progress = Color(0xFF6FCF97)
}

// Every role is set, so no Material default tint can show through.
private val AmoledColors = darkColorScheme(
    primary = Ink,
    onPrimary = Black,
    primaryContainer = Hairline,
    onPrimaryContainer = Ink,
    inversePrimary = Ink, // snackbar action
    secondary = InkMuted,
    onSecondary = Black,
    secondaryContainer = Hairline, // selected tab and segment
    onSecondaryContainer = Ink,
    tertiary = InkMuted,
    onTertiary = Black,
    tertiaryContainer = Hairline,
    onTertiaryContainer = Ink,
    background = Black,
    onBackground = Ink,
    surface = Black,
    onSurface = Ink,
    surfaceVariant = Hairline, // empty tracks and heatmap cells
    onSurfaceVariant = InkMuted,
    surfaceTint = Black,
    inverseSurface = Sheet, // snackbar
    inverseOnSurface = Ink,
    error = Danger,
    onError = Black,
    errorContainer = DangerContainer,
    onErrorContainer = Danger,
    outline = ControlEdge,
    outlineVariant = Hairline, // dividers
    scrim = Black,
    surfaceBright = Sheet,
    surfaceContainerLowest = Black,
    surfaceContainerLow = Sheet, // bottom sheets
    surfaceContainer = Sheet, // menus
    surfaceContainerHigh = Sheet, // dialogs
    surfaceContainerHighest = Sheet,
    surfaceDim = Black
)

/** Tabular numerals everywhere, so counts and dates never shift width. */
private val TabularTypography = Typography().run {
    val tnum = "tnum"
    copy(
        displayLarge = displayLarge.copy(fontFeatureSettings = tnum),
        displayMedium = displayMedium.copy(fontFeatureSettings = tnum),
        displaySmall = displaySmall.copy(fontFeatureSettings = tnum),
        headlineLarge = headlineLarge.copy(fontFeatureSettings = tnum),
        headlineMedium = headlineMedium.copy(fontFeatureSettings = tnum),
        headlineSmall = headlineSmall.copy(fontFeatureSettings = tnum),
        titleLarge = titleLarge.copy(fontFeatureSettings = tnum),
        titleMedium = titleMedium.copy(fontFeatureSettings = tnum),
        titleSmall = titleSmall.copy(fontFeatureSettings = tnum),
        bodyLarge = bodyLarge.copy(fontFeatureSettings = tnum),
        bodyMedium = bodyMedium.copy(fontFeatureSettings = tnum),
        bodySmall = bodySmall.copy(fontFeatureSettings = tnum),
        labelLarge = labelLarge.copy(fontFeatureSettings = tnum),
        labelMedium = labelMedium.copy(fontFeatureSettings = tnum),
        labelSmall = labelSmall.copy(fontFeatureSettings = tnum)
    )
}

/** Hairline edge for anything raised: on true black the sheet colour alone barely shows. */
@Composable
fun Modifier.sheetBorder(shape: Shape): Modifier =
    border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

@Composable
fun RecallTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Black.toArgb()
            window.navigationBarColor = Black.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(colorScheme = AmoledColors, typography = TabularTypography, content = content)
}
