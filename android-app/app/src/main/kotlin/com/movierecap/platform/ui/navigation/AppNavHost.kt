package com.movierecap.platform.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.ui.account.AccountScreen
import com.movierecap.platform.ui.auth.AuthScreen
import com.movierecap.platform.ui.home.HomeScreen
import com.movierecap.platform.ui.resource.ResourceDownloadScreen

enum class Screen { AUTH, HOME, RESOURCES, ACCOUNT, AUTORECAP }

/**
 * Lightweight state-based navigation (kept dependency-light). Auth-gated:
 * the app starts at AUTH while checking for an existing session and jumps to
 * HOME when one is found.
 */
@Composable
fun AppNavHost(container: AppContainer) {
    var screen by remember { mutableStateOf(Screen.AUTH) }
    var initialChecking by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val has = runCatching { container.authRepository.hasSession() }.getOrDefault(false)
        initialChecking = false
        if (has) screen = Screen.HOME
    }

    when (screen) {
        Screen.AUTH -> AuthScreen(
            authRepository = container.authRepository,
            deviceId = container.deviceId,
            deviceName = container.deviceName,
            initialChecking = initialChecking,
            onAuthenticated = { screen = Screen.HOME },
        )
        Screen.HOME -> HomeScreen(
            onNavigate = { screen = it },
        )
        Screen.RESOURCES -> ResourceDownloadScreen(
            resourceManager = container.resourceManager,
            onBack = { screen = Screen.HOME },
        )
        Screen.ACCOUNT -> AccountScreen(
            authRepository = container.authRepository,
            deviceId = container.deviceId,
            onBack = { screen = Screen.HOME },
            onSignedOut = { screen = Screen.AUTH },
        )
        Screen.AUTORECAP -> com.movierecap.platform.editor.autorecap.AutoRecapScreen(
            container = container,
            onBack = { screen = Screen.HOME },
        )
    }
}