package com.movierecap.platform.tts

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Gemini TTS (cloud). `gemini-3.8-flash-tts` is documented as supporting
 * Burmese (the Flash-Lite variant does not), and returns WAV audio through the
 * Interactions API.
 *
 * Voice ids are the documented prebuilt voice names; the voice's delivery
 * style is passed back as a `speech_metadata` annotation, which is how the API
 * is designed to be steered.
 */
class GeminiTtsProvider(
    private val apiKeyProvider: () -> String?,
) : TtsProvider {

    override val providerId: String = "gemini"
    override val displayName: String = "Gemini TTS (cloud)"
    override val supportsSpeed: Boolean = false
    override val supportsPitch: Boolean = false

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .build()

    /** The model is multilingual and Burmese-capable, so every voice is offered. */
    override suspend fun myanmarVoices(): List<TtsVoice> = GeminiVoices.all

    override suspend fun synthesize(settings: TtsSettings, text: String): ByteArray =
        withContext(Dispatchers.IO) {
            val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
                ?: throw TtsException("Gemini API key is not configured (Settings → Gemini).")
            val voice = settings.voiceId.takeIf { it.isNotBlank() } ?: GeminiVoices.all.first().id
            val payload = buildJsonObject {
                put("model", MODEL)
                putJsonArray("input") {
                    addJsonObject {
                        put("type", "user_input")
                        putJsonArray("content") {
                            addJsonObject {
                                put("type", "text")
                                put("text", text)
                                val style = GeminiVoices.styleOf(voice)
                                if (style.isNotBlank()) {
                                    putJsonArray("annotations") {
                                        addJsonObject {
                                            put("type", "speech_metadata")
                                            put("style", style)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                putJsonObject("response_format") { put("type", "audio") }
                putJsonObject("generation_config") {
                    putJsonArray("speech_config") { addJsonObject { put("voice", voice) } }
                }
            }
            val request = Request.Builder()
                .url(ENDPOINT)
                .header("x-goog-api-key", key)
                .post(payload.toString().toRequestBody(JSON))
                .build()
            client.newCall(request).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw TtsException(friendlyError(res.code, body))
                val encoded = extractAudio(body)
                    ?: throw TtsException("Gemini returned no audio for that text.")
                android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
            }
        }

    /** Pulls the last `steps[].content[]` audio block out of the interaction response. */
    private fun extractAudio(body: String): String? {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val steps = root["steps"]?.jsonArray ?: return null
        var data: String? = null
        steps.forEach { step ->
            val obj = step as? kotlinx.serialization.json.JsonObject ?: return@forEach
            if (obj["type"]?.jsonPrimitive?.content != "model_output") return@forEach
            obj["content"]?.jsonArray?.forEach { block ->
                val blockObj = block as? kotlinx.serialization.json.JsonObject ?: return@forEach
                if (blockObj["type"]?.jsonPrimitive?.content == "audio") {
                    blockObj["data"]?.jsonPrimitive?.content?.let { data = it }
                }
            }
        }
        return data
    }

    private fun friendlyError(code: Int, body: String): String = when {
        code == 400 && body.contains("voice", ignoreCase = true) ->
            "Gemini rejected that voice name. Pick one of the listed voices."
        code == 401 || code == 403 ->
            "Gemini rejected the API key (HTTP $code). Check it in Settings → Gemini."
        code == 429 -> "Gemini rate limit reached. Wait a moment and try again."
        else -> "Gemini TTS failed (HTTP $code): ${body.take(200)}"
    }

    private companion object {
        const val MODEL = "gemini-3.8-flash-tts"
        const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * The 30 prebuilt Gemini voices with their documented delivery style. Burmese
 * is supported by the model, so these are the narrator choices the app offers
 * instead of inventing Burmese voice names the API does not have.
 */
object GeminiVoices {

    private data class Entry(val name: String, val style: String)

    private val entries = listOf(
        Entry("Zephyr", "bright"),
        Entry("Puck", "upbeat"),
        Entry("Charon", "informative male narrator"),
        Entry("Kore", "firm female narrator"),
        Entry("Fenrir", "excitable"),
        Entry("Leda", "youthful, child-like"),
        Entry("Orus", "firm male narrator"),
        Entry("Aoede", "breezy female narrator"),
        Entry("Callirrhoe", "easy-going"),
        Entry("Autonoe", "bright"),
        Entry("Enceladus", "breathy"),
        Entry("Iapetus", "clear"),
        Entry("Umbriel", "easy-going"),
        Entry("Algieba", "smooth"),
        Entry("Despina", "smooth"),
        Entry("Erinome", "clear"),
        Entry("Algenib", "gravelly"),
        Entry("Rasalgethi", "informative"),
        Entry("Laomedeia", "upbeat"),
        Entry("Achernar", "soft"),
        Entry("Alnilam", "firm"),
        Entry("Schedar", "even"),
        Entry("Gacrux", "mature"),
        Entry("Pulcherrima", "forward"),
        Entry("Achird", "friendly"),
        Entry("Zubenelgenubi", "casual"),
        Entry("Vindemiatrix", "gentle"),
        Entry("Sadachbia", "lively"),
        Entry("Sadaltager", "knowledgeable"),
        Entry("Sulafat", "warm"),
    )

    val all: List<TtsVoice> = entries.map { entry ->
        TtsVoice(
            id = entry.name,
            name = "${entry.name} · ${entry.style}",
            labels = mapOf(
                "language" to "my",
                "provider" to "gemini",
                "style" to entry.style,
            ),
        )
    }

    fun styleOf(voiceId: String): String =
        entries.firstOrNull { it.name == voiceId }?.style.orEmpty()
}
