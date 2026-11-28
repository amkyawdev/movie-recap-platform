package com.movierecap.platform.core.network

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Persists the current session's access token (for the in-memory request
 * interceptor) and the rotating refresh token. Refresh tokens are stored only
 * to satisfy the wallet flow; they are never logged or sent in clear except to
 * the auth endpoints.
 */
private val Context.tokenDataStore by preferencesDataStore(name = "auth_tokens")

data class StoredTokens(
    val accessToken: String? = null,
    val refreshToken: String? = null,
)

class TokenStore(private val context: Context) {
    private companion object {
        val KEY_ACCESS = stringPreferencesKey("access_token")
        val KEY_REFRESH = stringPreferencesKey("refresh_token")
    }

    val tokens: Flow<StoredTokens> = context.tokenDataStore.data.map { p ->
        StoredTokens(accessToken = p[KEY_ACCESS], refreshToken = p[KEY_REFRESH])
    }

    suspend fun saveAccess(accessToken: String) {
        context.tokenDataStore.edit { it[KEY_ACCESS] = accessToken }
    }

    suspend fun save(tokens: StoredTokens) {
        context.tokenDataStore.edit {
            if (tokens.accessToken != null) it[KEY_ACCESS] = tokens.accessToken
            if (tokens.refreshToken != null) it[KEY_REFRESH] = tokens.refreshToken
        }
    }

    suspend fun clear() {
        context.tokenDataStore.edit {
            it.remove(KEY_ACCESS)
            it.remove(KEY_REFRESH)
        }
    }
}