package com.rarestardev.sample.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val TurboDarkColorScheme = darkColorScheme(
    primary = TurboPrimary,
    onPrimary = TurboOnPrimary,
    primaryContainer = TurboPrimaryContainer,
    onPrimaryContainer = TurboOnPrimaryContainer,
    secondary = TurboSecondary,
    onSecondary = TurboOnSecondary,
    tertiary = TurboTertiary,
    onTertiary = TurboOnTertiary,
    error = TurboError,
    onError = TurboOnError,
    background = TurboBackground,
    onBackground = TurboOnBackground,
    surface = TurboSurface,
    onSurface = TurboOnSurface,
    surfaceVariant = TurboSurfaceVariant,
    onSurfaceVariant = TurboOnSurfaceVariant,
    outline = TurboOutline,
    outlineVariant = TurboOutline,
    inverseSurface = TurboOnSurface,
    inverseOnSurface = TurboBackground,
    inversePrimary = TurboPrimaryContainer,
)

/**
 * Sample app theme is always dark so screenshots and the test UI stay consistent
 * across wallpapers and Android versions. Dynamic color is not used.
 */
@Composable
fun MDMTurboTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = false
            insets.isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(
        colorScheme = TurboDarkColorScheme,
        typography = Typography,
        content = content
    )
}