package com.movierecap.platform.ui.theme

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.movierecap.platform.R
import com.movierecap.platform.core.settings.ThemeMode

// Movie Render Studio visual direction: deep-purple cinematic surfaces with
// neon-violet / magenta accents (matches the supplied film-strip background).
val Background = Color(0xFF0B0614)
val Surface = Color(0xFF150B26)
val SurfaceHigh = Color(0xFF241041)
val Accent = Color(0xFFB47CFF)        // neon violet
val AccentNeon = Color(0xFFE9C7FF)    // light violet
val AccentDim = Color(0xFF7C1FFF)     // deep neon violet
val Online = Color(0xFF00E676)
val TextPrimary = Color(0xFFF3E8FF)
val TextSecondary = Color(0xFFB9A7D0)

/** Light-theme counterparts of the dark cinematic palette. */
val BackgroundLight = Color(0xFFF6F1FF)
val SurfaceLight = Color(0xFFFFFFFF)
val SurfaceHighLight = Color(0xFFEDE3FA)
val AccentLight = Color(0xFF7C3AED)
val TextPrimaryLight = Color(0xFF1B1024)
val TextSecondaryLight = Color(0xFF5B4A6E)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF14081F),
    primaryContainer = AccentDim,
    onPrimaryContainer = TextPrimary,
    secondary = AccentNeon,
    tertiary = AccentNeon,
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF6B5A85),
    error = Color(0xFFFF6B8B),
    onError = Color(0xFF2A0710),
)

private val LightColors = lightColorScheme(
    primary = AccentLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9DDFF),
    onPrimaryContainer = TextPrimaryLight,
    secondary = Color(0xFFA855F7),
    tertiary = Color(0xFF6D28D9),
    background = BackgroundLight,
    onBackground = TextPrimaryLight,
    surface = SurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = SurfaceHighLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFF8B7AA8),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

/**
 * Typography with generous line height. Burmese (Myanmar) script stacks
 * combining marks above and below the base glyph, so the Material default
 * line height clips it at larger font scales. Every role gets 1.45x line
 * height and no top/bottom trimming; the platform font family is kept so the
 * system Myanmar fallback is used.
 */
/**
 * Application font.
 *
 * If a licensed "Anthropic Sans" file is placed in `app/src/main/assets/fonts/`
 * (ttf or otf; woff2 must be converted), it is used automatically and nothing
 * else needs to change. Otherwise the bundled Inter (SIL OFL) is used, which is
 * the closest free geometric grotesque.
 */
private val ANTHROPIC_CANDIDATES = listOf(
    "fonts/AnthropicSans.ttf",
    "fonts/anthropic_sans.ttf",
    "fonts/AnthropicSans.otf",
    "fonts/anthropic_sans.otf",
)

@Composable
private fun appFontFamily(): FontFamily {
    val context = LocalContext.current
    return remember(context) {
        val asset = ANTHROPIC_CANDIDATES.firstOrNull { path ->
            runCatching { context.assets.open(path).close() }.isSuccess
        }
        if (asset != null) FontFamily(Font(asset, context.assets)) else InterFontFamily
    }
}

/**
 * Inter (SIL Open Font License) — a clean geometric grotesque in the spirit of
 * the font Claude uses, bundled so the UI does not fall back to Roboto.
 */
private val InterFontFamily = FontFamily(
    Font(R.font.inter, weight = FontWeight.Normal),
    Font(R.font.inter, weight = FontWeight.Medium),
    Font(R.font.inter, weight = FontWeight.SemiBold),
    Font(R.font.inter, weight = FontWeight.Bold),
)

private fun appTypography(family: FontFamily): Typography {
    val base = Typography()
    fun TextStyle.spacious() = copy(
        fontFamily = family,
        lineHeight = fontSize * 1.45f,
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        ),
    )
    return Typography(
        displayLarge = base.displayLarge.spacious(),
        displayMedium = base.displayMedium.spacious(),
        displaySmall = base.displaySmall.spacious(),
        headlineLarge = base.headlineLarge.spacious(),
        headlineMedium = base.headlineMedium.spacious(),
        headlineSmall = base.headlineSmall.spacious(),
        titleLarge = base.titleLarge.spacious(),
        titleMedium = base.titleMedium.spacious(),
        titleSmall = base.titleSmall.spacious(),
        bodyLarge = base.bodyLarge.spacious(),
        bodyMedium = base.bodyMedium.spacious(),
        bodySmall = base.bodySmall.spacious(),
        labelLarge = base.labelLarge.spacious(),
        labelMedium = base.labelMedium.spacious(),
        labelSmall = base.labelSmall.spacious(),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * App-wide cinematic background behind every screen. If a remote background
 * image URL is provided at build time (`-PBG_IMAGE_URL=...`, e.g. a licensed
 * anime/CDN image) it is loaded via Coil under a theme-aware scrim so text
 * keeps its contrast in both light and dark mode. Otherwise a theme-aware
 * gradient is used.
 */
@Composable
fun AppBackground(content: @Composable () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val gradient = if (dark) {
        Brush.verticalGradient(listOf(Color(0xFF08030F), Color(0xFF1B0636), Color(0xFF08030F)))
    } else {
        Brush.verticalGradient(listOf(BackgroundLight, SurfaceHighLight, BackgroundLight))
    }
    Box(modifier = Modifier.fillMaxSize().background(gradient)) {
        // Bundled artwork ships with the app; a build-time BG_IMAGE_URL still
        // overrides it when a licensed CDN image is configured.
        val url = com.movierecap.platform.BuildConfig.BG_IMAGE_URL
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.app_background),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Content panel: every label sits on this tinted surface instead of
        // directly on the artwork, so text keeps a known background colour in
        // both schemes.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f)),
        )

        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            val scrim = if (dark) {
                Brush.verticalGradient(listOf(Color(0xD90B0614), Color(0x990B0614), Color(0xF20B0614)))
            } else {
                Brush.verticalGradient(listOf(Color(0xE6F6F1FF), Color(0xB3F6F1FF), Color(0xF2F6F1FF)))
            }
            Box(Modifier.fillMaxSize().background(scrim))
        }
        content()
    }
}

@Composable
fun MovieRecapTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = AppShapes,
        typography = appTypography(appFontFamily()),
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

/**
 * System-bar icon contrast only. The bars themselves are transparent because
 * [androidx.activity.enableEdgeToEdge] is enabled in MainActivity, so the app
 * background shows through; setting `statusBarColor`/`navigationBarColor` here
 * is deprecated and no longer done.
 */
@Composable
fun ApplySystemBars(darkTheme: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            // The view context can be a ContextThemeWrapper/ContextWrapper (and
            // is a localised wrapper when ProvideAppLocale is active), so walk
            // up instead of casting.
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
}

/** Walks the ContextWrapper chain to the hosting Activity, if any. */
internal fun android.content.Context.findActivity(): Activity? {
    var ctx: android.content.Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
