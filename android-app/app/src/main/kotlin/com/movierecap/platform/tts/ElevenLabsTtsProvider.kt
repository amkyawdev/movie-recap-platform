package com.movierecap.platform.tts

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Cloud TTS provider (ElevenLabs). Credentials are never stored in source or
 * build config: the API key is supplied at runtime by the caller (normally
 * read from Keystore-backed storage) via [apiKeyProvider].
 *
 * Capability flags are intentionally conservative: the classic TTS endpoint
 * exposes stability/similarity, not speed or pitch, so this provider reports
 * them as unsupported rather than claiming features it cannot honour.
 */
class ElevenLabsTtsProvider(
    private val apiKeyProvider: () -> String?,
) : TtsProvider, VoiceCatalogProvider {

    override val providerId: String = "elevenlabs"
    override val displayName: String = "ElevenLabs (cloud)"
    override val supportsSpeed: Boolean = false
    override val supportsPitch: Boolean = false

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedVoices: List<TtsVoice>? = null

    /**
     * Every ElevenLabs voice can speak Burmese on the multilingual v4 model, so
     * the whole catalog is offered rather than filtering by a Burmese label
     * that these voices do not carry.
     */
    override suspend fun myanmarVoices(): List<TtsVoice> = voices()

    override suspend fun voices(): List<TtsVoice> = withContext(Dispatchers.IO) {
        if (cachedVoices == null) {
            cachedVoices = fetchVoices()
        }
        cachedVoices.orEmpty()
    }

    private fun fetchVoices(): List<TtsVoice> {
        val key = apiKeyProvider() ?: throw TtsException("ElevenLabs API key is not configured.")
        val request = Request.Builder()
            .url(BASE_URL + "/v1/voices")
            .header("xi-api-key", key)
            .get()
            .build()
        return client.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw TtsException("Voices request failed (HTTP ${res.code})")
            ElevenLabsVoicesParser.parseVoices(res.body?.string().orEmpty())
        }
    }

    override suspend fun synthesize(settings: TtsSettings, text: String): ByteArray =
        withContext(Dispatchers.IO) {
            val key = apiKeyProvider()
                ?: throw TtsException("ElevenLabs API key is not configured.")
            val payload = buildString {
                append("{\"text\":")
                append(Json.quote(text))
                append(",\"model_id\":\"eleven_v4\",\"voice_settings\":{\"stability\":0.5,\"similarity_boost\":0.75}}")
            }
            val request = Request.Builder()
                .url(BASE_URL + "/v1/text-to-speech/" + settings.voiceId)
                .header("xi-api-key", key)
                .header("Accept", "audio/mpeg")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) throw TtsException("TTS request failed (HTTP ${res.code})")
                res.body?.bytes() ?: throw TtsException("Empty synthesis response")
            }
        }

    private object Json {
        fun quote(s: String): String = kotlinx.serialization.json.JsonPrimitive(s).toString()
    }

    private companion object {
        const val BASE_URL = "https://api.elevenlabs.io"
    }
}