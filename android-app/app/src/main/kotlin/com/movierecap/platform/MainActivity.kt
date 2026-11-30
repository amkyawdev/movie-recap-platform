package com.movierecap.platform

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.movierecap.platform.core.settings.ThemeMode
import com.movierecap.platform.core.diagnostics.CrashLog
import com.movierecap.platform.ui.diagnostics.StartupErrorScreen
import com.movierecap.platform.ui.locale.ProvideAppLocale
import com.movierecap.platform.ui.navigation.AppNavHost
import com.movierecap.platform.ui.theme.ApplySystemBars
import com.movierecap.platform.ui.theme.MovieRecapTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            // Building the container can fail on a device (e.g. a platform
            // initializer is unavailable). Never let that kill the process:
            // show the reason and allow a retry instead of "keeps stopping".
            var attempt by remember { mutableIntStateOf(0) }
            val containerResult = remember(attempt) { runCatching { (application as MovieRecapApp).container } }
            val container = containerResult.getOrNull()

            if (container == null) {
                val error = containerResult.exceptionOrNull()
                LaunchedEffect(attempt) { error?.let { CrashLog.record(this@MainActivity, it) } }
                MovieRecapTheme(darkTheme = true) {
                    com.movierecap.platform.ui.theme.AppBackground {
                        StartupErrorScreen(error = error, onRetry = { attempt++ })
                    }
                }
                return@setContent
            }

            val themeModeName by container.appSettings.themeMode.collectAsState(initial = ThemeMode.DARK.name)
            val themeMode = runCatching { ThemeMode.valueOf(themeModeName) }.getOrDefault(ThemeMode.DARK)
            val locale by container.appSettings.locale.collectAsState(initial = "en")
            val dark = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            MovieRecapTheme(themeMode = themeMode) {
                ProvideAppLocale(locale) {
                    ApplySystemBars(darkTheme = dark)
                    com.movierecap.platform.ui.theme.AppBackground {
                        AppNavHost(container)
                    }
                }
            }
        }
    }
}