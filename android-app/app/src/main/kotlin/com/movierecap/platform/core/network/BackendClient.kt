package com.movierecap.platform.core.network

import com.movierecap.platform.BuildConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** JSON errors returned by the Worker. */
@Serializable
data class ApiErrorBody(val error: ApiErrorDetail? = null)

@Serializable
data class ApiErrorDetail(val code: String? = null, val message: String? = null)

class ApiException(
    val statusCode: Int,
    val code: String?,
    message: String,
) : IOException(message)

/** Shared kotlinx.serialization configuration for this module. */
object Json {
    val json = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}

/**
 * Thin OkHttp client for the Cloudflare Worker API. Adds the Bearer access
 * token, refreshes once on 401, and parses typed JSON errors.
 *
 * Credentials never live in BuildConfig; the access token is held in memory
 * (from [TokenStore]) and the refresh rotation is delegated to the
 * [refreshHook] wired by the AppContainer after AuthRepository is created.
 */
class BackendClient(
    private val tokenStore: TokenStore,
) {
    private val baseUrl: String = BuildConfig.BACKEND_BASE_URL.trimEnd('/') + BuildConfig.API_VERSION

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile var accessToken: String? = null

    /** Set by AppContainer once AuthRepository exists. Returns true if a new access token was issued. */
    @Volatile var refreshHook: suspend () -> Boolean = { false }

    suspend fun setAccessToken(token: String?) {
        accessToken = token
        if (token != null) tokenStore.saveAccess(token)
    }

    suspend fun clearAccessToken() {
        accessToken = null
        tokenStore.clear()
    }

    suspend fun get(path: String, headers: Map<String, String> = emptyMap()): Response =
        request("GET", path, null, headers)

    suspend fun post(path: String, bodyJson: String? = null, headers: Map<String, String> = emptyMap()): Response =
        request("POST", path, bodyJson, headers)

    suspend fun delete(path: String, headers: Map<String, String> = emptyMap()): Response =
        request("DELETE", path, null, headers)

    /** Raw request used by downloads with Range+continuation headers. */
    suspend fun raw(path: String, headers: Map<String, String> = emptyMap()): Response =
        request("GET", path, null, headers)

    private suspend fun request(
        method: String,
        path: String,
        bodyJson: String?,
        headers: Map<String, String>,
        retry: Boolean = true,
    ): Response {
        val url = if (path.startsWith("http")) path else baseUrl + path
        val builder = Request.Builder().url(url).method(method, bodyJson?.toRequestBody(JSON_MEDIA))
        accessToken?.let { builder.header("Authorization", "Bearer $it") }
        headers.forEach { (k, v) -> builder.header(k, v) }
        // OkHttp's execute() is blocking; never let it run on the main thread.
        val response = withContext(Dispatchers.IO) { client.newCall(builder.build()).execute() }
        if (response.code == 401 && retry) {
            response.close()
            if (refreshHook()) {
                return request(method, path, bodyJson, headers, retry = false)
            }
            throw ApiException(401, "unauthorized", "Session expired")
        }
        if (!response.isSuccessful) {
            val body = response.body?.string()
            val err = runCatching {
                Json.json.decodeFromString<ApiErrorBody>(body ?: "").error
            }.getOrNull()
            val code = err?.code ?: "http_${response.code}"
            // Surface the server's own message when present (e.g. "This Gmail is
            // already registered", "pending admin approval", etc.).
            val message = err?.message?.takeIf { it.isNotBlank() } ?: readable(response.code)
            throw ApiException(response.code, code, message)
        }
        return response
    }

    private fun readable(code: Int): String = when (code) {
        400 -> "Bad request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not found"
        429 -> "Rate limited"
        501 -> "Feature not configured on the server"
        else -> "Server error (HTTP $code)"
    }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}