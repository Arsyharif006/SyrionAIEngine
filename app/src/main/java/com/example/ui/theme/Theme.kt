package com.example.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val BunnyDarkColorScheme = darkColorScheme(
    primary = BunnyWhite,
    onPrimary = BunnyBlack,
    primaryContainer = BunnySurfaceElevated,
    onPrimaryContainer = BunnyTextPrimary,
    secondary = SyrionMidnightAccent,
    onSecondary = BunnyWhite,
    secondaryContainer = BunnySurfaceHighlight,
    onSecondaryContainer = BunnyTextPrimary,
    tertiary = SyrionElectricBlue,
    onTertiary = BunnyWhite,
    background = BunnyBlack,
    onBackground = BunnyTextPrimary,
    surface = BunnyObsidian,
    onSurface = BunnyTextPrimary,
    surfaceVariant = BunnySurface,
    onSurfaceVariant = BunnyTextSecondary,
    outline = BunnyBorder,
    outlineVariant = BunnyBorderBright,
    error = BunnyDanger,
    onError = BunnyWhite
)

@Composable
fun BunnyTLTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            @Suppress("DEPRECATION")
            run {
                window.statusBarColor = BunnyBlack.toArgb()
                window.navigationBarColor = BunnyBlack.toArgb()
            }
        }
    }

    MaterialTheme(
        colorScheme = BunnyDarkColorScheme,
        typography = BunnyTypography,
        content = content
    )
}
