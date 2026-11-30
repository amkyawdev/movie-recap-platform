package com.movierecap.platform.auth

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class OtpRequest(val email: String)

@Serializable
data class RegisterRequest(val email: String, val displayName: String? = null)

@Serializable
data class RegisterResult(val ok: Boolean = false, val pending: Boolean = false, val userId: Long? = null, val message: String? = null)

@Serializable
data class LoginVerifyRequest(
    val email: String,
    val code: String,
    val deviceId: String,
    val deviceName: String? = null,
)

@Serializable
data class OtpResponse(val ok: Boolean = false, val message: String? = null)

@Serializable
data class OtpVerifyRequest(
    val email: String,
    val code: String,
    val deviceId: String,
    val deviceName: String? = null,
    val displayName: String? = null,
)

@Serializable
data class AppUser(
    val id: Long,
    val email: String,
    val displayName: String? = null,
    val status: String,
    val roles: List<String> = emptyList(),
)

@Serializable
data class AuthResult(
    val accessToken: String,
    val refreshToken: String,
    val refreshFamily: String,
    val sessionId: String,
    val user: AppUser,
)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class SessionInfo(
    val id: String,
    val deviceId: String,
    val deviceName: String? = null,
    val revokedAt: String? = null,
    val lastUsedAt: String? = null,
)

@Serializable
data class SessionsResponse(val sessions: List<SessionInfo> = emptyList())

@Serializable
data class PairingCodeResponse(val code: String, val expiresInSeconds: Long)

@Serializable
data class AccountStatusResponse(val user: AppUser? = null, val sessionId: String? = null, val status: String? = null)

@Serializable
data class FeatureFlagDoc(
    val key: String,
    val value: JsonObject? = null,
)