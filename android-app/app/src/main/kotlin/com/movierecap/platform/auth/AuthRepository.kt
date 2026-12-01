package com.movierecap.platform.auth

import com.movierecap.platform.core.network.BackendClient
import com.movierecap.platform.core.network.Json
import com.movierecap.platform.core.network.StoredTokens
import com.movierecap.platform.core.network.TokenStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject

/** Thrown when a registration is awaiting admin approval (HTTP 202 pending_approval). */
class PendingApprovalException : Exception("Your registration is pending admin approval. You will be able to sign in once an admin approves it.")

/**
 * AuthRepository: email-OTP registration/login, refresh rotation, session
 * management and Telegram pairing-code generation. All credentials are handled
 * by the backend; the device only ever holds access + rotating refresh tokens.
 */
class AuthRepository(
    private val client: BackendClient,
    private val tokenStore: TokenStore,
) {
    // ---- OTP ---------------------------------------------------------------
    /** Login step 1: requests a login code delivered to the ADMIN bot only. */
    suspend fun requestOtp(email: String): OtpResponse {
        val res = client.post("/auth/login", Json.json.encodeToString(OtpRequest(email)))
        res.use { body ->
            if (body.code == 202) throw PendingApprovalException()
            return Json.json.decodeFromString<OtpResponse>(body.body!!.string())
        }
    }

    /** Registration (no email/OTP): creates a PENDING account for admin approval. */
    suspend fun register(email: String, displayName: String?): RegisterResult {
        val res = client.post("/auth/register", Json.json.encodeToString(RegisterRequest(email, displayName)))
        res.use { body ->
            return Json.json.decodeFromString<RegisterResult>(body.body!!.string())
        }
    }

    /** Login step 2: verifies the code the user got from the admin (reusable until it expires). */
    suspend fun verifyLogin(email: String, code: String, deviceId: String, deviceName: String?): AuthResult {
        val res = client.post(
            "/auth/verify-login",
            Json.json.encodeToString(LoginVerifyRequest(email, code, deviceId, deviceName)),
        )
        res.use { body ->
            val result = Json.json.decodeFromString<AuthResult>(body.body!!.string())
            tokenStore.save(StoredTokens(accessToken = result.accessToken, refreshToken = result.refreshToken))
            client.setAccessToken(result.accessToken)
            return result
        }
    }

    suspend fun verifyOtp(email: String, code: String, deviceId: String, deviceName: String?, displayName: String? = null): AuthResult {
        val res = client.post(
            "/auth/verify-otp",
            Json.json.encodeToString(OtpVerifyRequest(email, code, deviceId, deviceName, displayName)),
        )
        res.use { body ->
            if (body.code == 202) {
                // Pending admin approval (registration not yet accepted).
                throw PendingApprovalException()
            }
            val result = Json.json.decodeFromString<AuthResult>(body.body!!.string())
            tokenStore.save(
                StoredTokens(
                    accessToken = result.accessToken,
                    refreshToken = result.refreshToken,
                ),
            )
            client.setAccessToken(result.accessToken)
            return result
        }
    }

    // ---- Session lifecycle ---------------------------------------------------
    /** Rotate the stored refresh token; returns true if a new access token was issued. */
    suspend fun refreshCurrentSession(): Boolean {
        val refresh = tokenStore.tokens.first().refreshToken ?: return false
        val res = runCatching {
            client.post("/auth/refresh", Json.json.encodeToString(RefreshRequest(refresh)))
        }.getOrElse { return false }
        res.use { body ->
            if (!res.isSuccessful) {
                tokenStore.clear()
                client.setAccessToken(null)
                return false
            }
            val result = Json.json.decodeFromString<AuthResult>(body.body!!.string())
            tokenStore.save(
                StoredTokens(
                    accessToken = result.accessToken,
                    refreshToken = result.refreshToken,
                ),
            )
            client.setAccessToken(result.accessToken)
            return true
        }
    }

    suspend fun logout() {
        val refresh = tokenStore.tokens.first().refreshToken
        if (refresh != null) {
            runCatching {
                client.post("/auth/logout", Json.json.encodeToString(RefreshRequest(refresh)))
            }
        }
        tokenStore.clear()
        client.setAccessToken(null)
    }

    suspend fun logoutAll() {
        runCatching { client.post("/auth/logout-all") }
    }

    suspend fun me(): AppUser? {
        val res = client.get("/auth/me")
        res.use { body ->
            val payload = kotlinx.serialization.json.Json.parseToJsonElement(body.body!!.string())
            val userElement = payload.jsonObject["user"] ?: return null
            return Json.json.decodeFromJsonElement(AppUser.serializer(), userElement)
        }
    }

    suspend fun sessionStatus(): AccountStatusResponse? {
        return runCatching {
            val res = client.get("/auth/account-status")
            res.use { body ->
                Json.json.decodeFromString<AccountStatusResponse>(body.body!!.string())
            }
        }.getOrNull()
    }

    suspend fun sessions(): List<SessionInfo> {
        val res = client.get("/auth/sessions")
        res.use { body ->
            return Json.json.decodeFromString<SessionsResponse>(body.body!!.string()).sessions
        }
    }

    suspend fun revokeSession(sessionId: String) {
        client.delete("/auth/sessions/$sessionId")
    }

    suspend fun generatePairingCode(): PairingCodeResponse {
        val res = client.post("/pairing")
        res.use { body ->
            return Json.json.decodeFromString<PairingCodeResponse>(body.body!!.string())
        }
    }

    /** Whether a valid session is present locally (access token non-null). */
    /**
     * Cold-start session check. Reads the *persisted* tokens (the in-memory
     * access token is not restored yet when this runs) and seeds the client, so
     * a signed-in user is not asked to log in again after relaunching the app.
     */
    suspend fun hasSession(): Boolean {
        val stored = runCatching { tokenStore.tokens.first() }.getOrNull() ?: return false
        if (stored.refreshToken.isNullOrBlank()) return false
        if (client.accessToken == null) client.setAccessToken(stored.accessToken)
        return true
    }
}