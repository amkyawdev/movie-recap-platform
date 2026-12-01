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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.movierecap.platform.core.diagnostics.CrashLog
import com.movierecap.platform.core.settings.ThemeMode
import com.movierecap.platform.ui.diagnostics.StartupErrorScreen
import com.movierecap.platform.ui.diagnostics.toDetails
import com.movierecap.platform.ui.locale.ProvideAppLocale
import com.movierecap.platform.ui.navigation.AppNavHost
import com.movierecap.platform.ui.theme.AppBackground
import com.movierecap.platform.ui.theme.ApplySystemBars
import com.movierecap.platform.ui.theme.MovieRecapTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            var attempt by remember { mutableIntStateOf(0) }

            // If the previous run died, show why instead of silently dying
            // again ("Movie Recap keeps stopping" gave no information at all).
            val previousCrash = remember(attempt) { CrashLog.lastCrash(this@MainActivity) }
            var showCrash by remember(attempt) { mutableStateOf(previousCrash != null) }
            if (showCrash && previousCrash != null) {
                MovieRecapTheme(darkTheme = true) {
                    AppBackground {
                        StartupErrorScreen(
                            title = "The previous run stopped",
                            details = previousCrash,
                            primaryLabel = "Continue",
                            onPrimary = {
                                CrashLog.clear(this@MainActivity)
                                showCrash = false
                            },
                            secondaryLabel = "Try again from scratch",
                            onSecondary = {
                                showCrash = false
                                attempt++
                            },
                        )
                    }
                }
                return@setContent
            }

            // Building the container can fail on a device; never let that kill
            // the process, show the reason and allow a retry.
            val containerResult = remember(attempt) {
                runCatching { (application as MovieRecapApp).container }
            }
            val container = containerResult.getOrNull()
            if (container == null) {
                val error = containerResult.exceptionOrNull()
                LaunchedEffect(attempt) { error?.let { CrashLog.record(this@MainActivity, it) } }
                MovieRecapTheme(darkTheme = true) {
                    AppBackground {
                        StartupErrorScreen(
                            title = "Startup failed",
                            details = error?.toDetails() ?: "Unknown error",
                            primaryLabel = "Try again",
                            onPrimary = { attempt++ },
                        )
                    }
                }
                return@setContent
            }

            val themeModeName by container.appSettings.themeMode.collectAsState(initial = ThemeMode.DARK.name)
            val themeMode = runCatching { ThemeMode.valueOf(themeModeName) }.getOrDefault(ThemeMode.DARK)
            val dark = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            val locale by container.appSettings.locale.collectAsState(initial = "en")

            MovieRecapTheme(themeMode = themeMode) {
                ProvideAppLocale(locale) {
                    ApplySystemBars(darkTheme = dark)
                    AppBackground {
                        AppNavHost(container)
                    }
                }
            }
        }
    }
}
