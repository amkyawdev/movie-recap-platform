package com.movierecap.platform.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.movierecap.platform.core.settings.ThemeMode

// Movie Render Studio visual direction: near-black surfaces, crimson +
// neon-red accents. Green is reserved strictly for "online/ok" indicators.
val Background = Color(0xFF050505)
val Surface = Color(0xFF141416)
val SurfaceHigh = Color(0xFF1E1E21)
val Accent = Color(0xFFFF1744)
val AccentNeon = Color(0xFFFF3D5A)
val AccentDim = Color(0xFF7F0D22)
val Online = Color(0xFF00E676)
val TextPrimary = Color(0xFFF5F5F5)
val TextSecondary = Color(0xFF9E9E9E)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = AccentNeon,
    tertiary = AccentDim,
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceHigh,
    error = Color(0xFFFF6B6B),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFC62828),
    onPrimary = Color.White,
    secondary = Color(0xFFE0435F),
    tertiary = Color(0xFF7F0D22),
    background = Color(0xFFFBFBFC),
    onBackground = Color(0xFF1C1B1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1C1B1F),
    surfaceVariant = Color(0xFFEFE6E6),
    error = Color(0xFFB3261E),
)

private val AppShapes = Shapes()

@Composable
fun MovieRecapTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = AppShapes,
        typography = Typography(),
        content = content,
    )
}

@Composable
fun MovieRecapTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MovieRecapTheme(darkTheme = dark, content = content)
}

@Composable
fun ApplySystemBars(activity: Activity, darkTheme: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: activity.window
            val bg = if (darkTheme) Background else Color(0xFFFBFBFC)
            window.statusBarColor = bg.toArgb()
            window.navigationBarColor = bg.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
}