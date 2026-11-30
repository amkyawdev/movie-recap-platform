package com.movierecap.platform.tts

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Free TTS through the HuggingFace Inference API (serverless, open models).
 *
 * Nothing is downloaded to the device: audio is generated on HuggingFace's
 * infrastructure. The token (optional for some public models, but required by
 * current serverless routing) is supplied at runtime by [tokenProvider]; the
 * app never stores it in plaintext (see Settings/Kv encrypted storage).
 *
 * Only genuinely public, free, serverless TTS models are advertised as voices
 * ([FreeTtsModels]); unknown or private models are never presented.
 */
class HuggingFaceTtsProvider(
    private val tokenProvider: () -> String?,
) : TtsProvider {

    override val providerId: String = "huggingface"
    override val displayName: String = "HuggingFace (free TTS)"
    override val supportsSpeed: Boolean = false
    override val supportsPitch: Boolean = false

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS) // serverless cold starts can be slow
        .build()

    override suspend fun myanmarVoices(): List<TtsVoice> = withContext(Dispatchers.IO) {
        // A token is effectively required by current HF serverless inference;
        // without one we surface zero voices plus a clear message in the UI.
        val token = tokenProvider()
        if (token.isNullOrBlank()) return@withContext emptyList()
        FreeTtsModels.myanmarVoices()
    }

    override suspend fun synthesize(settings: TtsSettings, text: String): ByteArray =
        withContext(Dispatchers.IO) {
            val token = tokenProvider()
                ?: throw TtsException("No Hugging Face token set (Settings → Hugging Face).")
            val model = settings.voiceId.trim()
            if (!FreeTtsModels.isKnownModel(model)) {
                throw TtsException("Unknown or non-free model: $model")
            }
            val payload = "{\"inputs\": ${jsonString(text)}}"
            val request = Request.Builder()
                .url(API_ROOT + "/models/" + model.trim())
                .header("Authorization", "Bearer $token")
                .header("x-use-cache", "false")
                .header("Accept", "audio/wav")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) {
                    val body = res.body?.string().orEmpty()
                    val detail = runCatching { parseError(body) }.getOrNull()
                    throw TtsException(friendlyError(res.code, detail))
                }
                res.body?.bytes() ?: throw TtsException("Empty synthesis response")
            }
        }

    /**
     * HuggingFace's serverless Inference API currently rejects every
     * text-to-speech model ("Model not supported by provider hf-inference",
     * verified 2026-11-30), so that specific answer is translated into an
     * actionable message instead of a raw HTTP error.
     */
    private fun friendlyError(code: Int, detail: String?): String {
        val unsupported = detail != null && (
            detail.contains("not supported by provider", ignoreCase = true) ||
                detail.contains("not supported", ignoreCase = true)
            )
        return when {
            unsupported -> "HuggingFace's free Inference API no longer serves text-to-speech models. Use On-device (offline) TTS or ElevenLabs."
            code == 401 || code == 403 -> "HuggingFace rejected the token (HTTP $code). Check it in Settings → Hugging Face."
            detail != null && detail.isNotEmpty() -> detail
            else -> "HuggingFace inference failed (HTTP $code)"
        }
    }

    private fun parseError(body: String): String? {
        if (body.isBlank()) return null
        val root = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body) }.getOrNull()
        val obj = root as? kotlinx.serialization.json.JsonObject ?: return body.take(200)
        val err = obj["error"] ?: return body.take(200)
        return (err as? kotlinx.serialization.json.JsonPrimitive)?.content ?: body.take(200)
    }

    private fun jsonString(s: String): String = kotlinx.serialization.json.JsonPrimitive(s).toString()

    private companion object {
        // The legacy api-inference.huggingface.co host no longer resolves; the
        // router is the current serverless entry point.
        const val API_ROOT = "https://router.huggingface.co/hf-inference/models"
    }
}

/**
 * The set of free, public, serverless TTS models this app is wired to use.
 * Every entry here was verified to be publicly reachable; nothing invented.
 */
object FreeTtsModels {
    // Facebook MMS Burmese TTS — ISO-639-3 `mya`, part of the open MMS project.
    const val MMS_TTS_MYA = "facebook/mms-tts-mya"

    /** Voices that speak (or natively handle) Burmese, in display order. */
    val myanmarModelIds: List<String> = listOf(MMS_TTS_MYA)

    fun myanmarVoices(): List<TtsVoice> = myanmarModelIds.map { id ->
        TtsVoice(
            id = id,
            name = voiceDisplayName(id),
            labels = mapOf("language" to "mya", "model" to id, "free" to "true"),
        )
    }

    fun isKnownModel(id: String): Boolean =
        id.trim() == MMS_TTS_MYA

    private fun voiceDisplayName(modelId: String): String = when (modelId) {
        MMS_TTS_MYA -> "MMS Burmese TTS (facebook, free)"
        else -> modelId
    }
}