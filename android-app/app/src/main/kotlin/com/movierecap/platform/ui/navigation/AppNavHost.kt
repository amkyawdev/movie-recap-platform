package com.movierecap.platform.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.ui.account.AccountScreen
import com.movierecap.platform.ui.auth.AuthScreen
import com.movierecap.platform.ui.editor.EditorScreen
import com.movierecap.platform.ui.main.MainShell
import com.movierecap.platform.ui.onboarding.OnboardingScreen
import com.movierecap.platform.ui.render.RenderScreen
import com.movierecap.platform.ui.resource.ResourceDownloadScreen
import com.movierecap.platform.ui.settings.SettingsScreen
import com.movierecap.platform.ui.tts.TtsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

enum class Screen { ONBOARDING, AUTH, HOME, ACCOUNT, EDITOR, TTS, RENDER, SETTINGS, RESOURCES }

/**
 * Lightweight state-based navigation (kept dependency-light). Flow:
 * onboarding → auth → home → feature screens. Auth is session-gated: if a
 * valid session is found the app skips the auth form.
 */
@Composable
fun AppNavHost(container: AppContainer) {
    var screen by remember { mutableStateOf(Screen.ONBOARDING) }
    var renderProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var sessionCheckDone by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun go(s: Screen) {
        if (s == Screen.RENDER) renderProjectId = null
        screen = s
    }

    LaunchedEffect(container.appSettings) {
        val done = runCatching { container.appSettings.onboardingDone.first() }.getOrDefault(false)
        if (done) screen = Screen.AUTH
    }

    // Session check must never hang the "checking" screen (e.g. offline or a
    // placeholder backend): give it a hard timeout and fall back to showing the
    // login form. A real session skips the form.
    LaunchedEffect(Unit) {
        val has = runCatching {
            withTimeout(6_000) { container.authRepository.hasSession() }
        }.getOrDefault(false)
        sessionCheckDone = true
        if (has) screen = Screen.HOME
    }

    // System Back from any sub-screen returns to the shell instead of exiting
    // the app. Inside the shell, MainShell handles tab-level Back itself.
    BackHandler(enabled = screen != Screen.ONBOARDING && screen != Screen.AUTH && screen != Screen.HOME) {
        screen = Screen.HOME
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
            initialChecking = !sessionCheckDone,
            onAuthenticated = { screen = Screen.HOME },
        )
        Screen.HOME -> MainShell(
            container = container,
            onOpenAccount = { screen = Screen.ACCOUNT },
            onOpenResources = { screen = Screen.RESOURCES },
        )
        Screen.ACCOUNT -> AccountScreen(
            authRepository = container.authRepository,
            deviceId = container.deviceId,
            onBack = { screen = Screen.SETTINGS },
            onSignedOut = { screen = Screen.AUTH },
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
            onOpenResources = { screen = Screen.RESOURCES },
        )
        Screen.RESOURCES -> ResourceDownloadScreen(
            resourceManager = container.resourceManager,
            onBack = { screen = Screen.HOME },
        )
    }
}