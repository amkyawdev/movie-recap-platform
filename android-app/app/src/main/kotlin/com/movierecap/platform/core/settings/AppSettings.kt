package com.movierecap.platform.core.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "app_settings")

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/**
 * Non-secret app preferences (locale, theme, onboarding flag). Tokens and
 * provider keys are NOT stored here — they go through
 * [com.movierecap.platform.core.security.KeystorePrefs] (Keystore-backed).
 */
class AppSettings(private val context: Context) {
    private companion object {
        val KEY_LOCALE = stringPreferencesKey("locale")
        val KEY_THEME = stringPreferencesKey("theme_mode")
        val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }

    val locale: Flow<String> = context.settingsDataStore.data.map { it[KEY_LOCALE] ?: "en" }
    val themeMode: Flow<String> = context.settingsDataStore.data.map { it[KEY_THEME] ?: ThemeMode.DARK.name }
    val onboardingDone: Flow<Boolean> = context.settingsDataStore.data.map { it[KEY_ONBOARDING_DONE] ?: false }

    suspend fun setLocale(value: String) {
        context.settingsDataStore.edit { it[KEY_LOCALE] = value }
    }

    suspend fun setThemeMode(value: ThemeMode) {
        context.settingsDataStore.edit { it[KEY_THEME] = value.name }
    }

    suspend fun setOnboardingDone() {
        context.settingsDataStore.edit { it[KEY_ONBOARDING_DONE] = true }
    }
}