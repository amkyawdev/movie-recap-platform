package com.movierecap.platform.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.ui.account.AccountScreen
import com.movierecap.platform.ui.auth.AuthScreen
import com.movierecap.platform.ui.editor.EditorScreen
import com.movierecap.platform.ui.home.HomeScreen
import com.movierecap.platform.ui.onboarding.OnboardingScreen
import com.movierecap.platform.ui.render.RenderScreen
import com.movierecap.platform.ui.resource.ResourceDownloadScreen
import com.movierecap.platform.ui.settings.SettingsScreen
import com.movierecap.platform.ui.tts.TtsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class Screen { ONBOARDING, AUTH, HOME, RESOURCES, ACCOUNT, AUTORECAP, EDITOR, TTS, RENDER, SETTINGS }

/**
 * Lightweight state-based navigation (kept dependency-light). Flow:
 * onboarding → auth → home → feature screens. Auth is session-gated: if a
 * valid session is found the app skips the auth form.
 */
@Composable
fun AppNavHost(container: AppContainer) {
    var screen by remember { mutableStateOf(Screen.ONBOARDING) }
    var renderProjectId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun go(s: Screen) {
        if (s == Screen.RENDER) renderProjectId = null
        screen = s
    }

    LaunchedEffect(container.appSettings) {
        val done = runCatching { container.appSettings.onboardingDone.first() }.getOrDefault(false)
        if (done) screen = Screen.AUTH
    }

    when (screen) {
        Screen.ONBOARDING -> OnboardingScreen(
            container = container,
            onGetStarted = {
                scope.launch { container.appSettings.setOnboardingDone() }
                screen = Screen.AUTH
            },
        )
        Screen.AUTH -> AuthScreen(
            authRepository = container.authRepository,
            deviceId = container.deviceId,
            deviceName = container.deviceName,
            initialChecking = true,
            onAuthenticated = { screen = Screen.HOME },
        )
        Screen.HOME -> HomeScreen(onNavigate = ::go)
        Screen.RESOURCES -> ResourceDownloadScreen(
            resourceManager = container.resourceManager,
            onBack = { screen = Screen.HOME },
        )
        Screen.ACCOUNT -> AccountScreen(
            authRepository = container.authRepository,
            deviceId = container.deviceId,
            onBack = { screen = Screen.SETTINGS },
            onSignedOut = { screen = Screen.AUTH },
        )
        Screen.AUTORECAP -> com.movierecap.platform.editor.autorecap.AutoRecapScreen(
            container = container,
            onBack = { screen = Screen.HOME },
        )
        Screen.EDITOR -> EditorScreen(
            container = container,
            onBack = { screen = Screen.HOME },
            onRender = { id ->
                renderProjectId = id
                screen = Screen.RENDER
            },
        )
        Screen.TTS -> TtsScreen(
            container = container,
            onBack = { screen = Screen.HOME },
        )
        Screen.RENDER -> RenderScreen(
            container = container,
            initialProjectId = renderProjectId,
            onBack = { screen = Screen.HOME },
        )
        Screen.SETTINGS -> SettingsScreen(
            container = container,
            onBack = { screen = Screen.HOME },
            onOpenAccount = { screen = Screen.ACCOUNT },
        )
    }
}