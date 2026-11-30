package com.movierecap.platform.ui.theme

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.movierecap.platform.core.settings.ThemeMode

// Movie Render Studio visual direction: deep-purple cinematic surfaces with
// neon-violet / magenta accents (matches the supplied film-strip background).
val Background = Color(0xFF0B0614)
val Surface = Color(0xFF161022)
val SurfaceHigh = Color(0xFF211633)
val Accent = Color(0xFFA855F7)        // neon violet
val AccentNeon = Color(0xFFC084FC)    // light violet
val AccentDim = Color(0xFF6D28D9)     // deep violet
val Online = Color(0xFF00E676)
val TextPrimary = Color(0xFFF3E8FF)
val TextSecondary = Color(0xFFB9A7D0)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF14081F),
    secondary = AccentNeon,
    tertiary = AccentDim,
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceHigh,
    error = Color(0xFFFF6B8B),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF7C3AED),
    onPrimary = Color.White,
    secondary = Color(0xFFA855F7),
    tertiary = Color(0xFF6D28D9),
    background = Color(0xFFF6F1FF),
    onBackground = Color(0xFF1B1024),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1024),
    surfaceVariant = Color(0xFFEDE3FA),
    error = Color(0xFFB3261E),
)

/**
 * App-wide cinematic background behind every screen. If a remote background
 * image URL is provided at build time (`-PBG_IMAGE_URL=...`, e.g. a licensed
 * anime/CDN image) it is loaded via Coil over a dark purple gradient, with a
 * scrim for text contrast. Otherwise the gradient alone is used.
 */
@Composable
fun AppBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0B0614),
                        Color(0xFF1A0B2E),
                        Color(0xFF0B0614),
                    ),
                ),
            ),
    ) {
        val url = com.movierecap.platform.BuildConfig.BG_IMAGE_URL
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color(0xD90B0614), Color(0x990B0614), Color(0xF20B0614)),
                    ),
                ),
            )
        }
        content()
    }
}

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