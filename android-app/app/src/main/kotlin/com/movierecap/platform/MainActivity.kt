package com.movierecap.platform

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.movierecap.platform.core.settings.ThemeMode
import com.movierecap.platform.ui.locale.ProvideAppLocale
import com.movierecap.platform.ui.navigation.AppNavHost
import com.movierecap.platform.ui.theme.ApplySystemBars
import com.movierecap.platform.ui.theme.MovieRecapTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val container = (application as MovieRecapApp).container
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