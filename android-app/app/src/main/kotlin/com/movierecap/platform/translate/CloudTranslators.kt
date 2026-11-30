package com.movierecap.platform.translate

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

private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

internal fun translationPrompt(targetLanguage: String): String {
    val languageName = when (targetLanguage.lowercase()) {
        "my" -> "Burmese (Myanmar script)"
        "en" -> "English"
        else -> targetLanguage
    }
    return "You are a professional subtitle translator. Translate the user's text into $languageName. " +
        "If the input lines start with a number and a pipe (e.g. \"3|text\"), keep that exact numbering and one line per number, " +
        "and translate only the text after the pipe. Do not add notes, explanations or quotes. Preserve line breaks."
}

/** Gemini text model used for translation (key comes from Settings). */
class GeminiTranslator(
    private val apiKeyProvider: () -> String?,
    private val model: String = DEFAULT_MODEL,
) : TextTranslator {

    override val id: String = "gemini-translate"
    override val displayName: String = "Gemini ($model)"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    override suspend fun translate(text: String, targetLanguage: String): String = withContext(Dispatchers.IO) {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Gemini API key is not configured (Settings → Gemini).")
        val payload = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        addJsonObject { put("text", translationPrompt(targetLanguage) + "\n\n" + text) }
                    }
                }
            }
            putJsonObject("generationConfig") { put("temperature", 0.2) }
        }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", key)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(request).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException("Gemini translate failed (HTTP ${res.code}): ${body.take(200)}")
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: throw IllegalStateException("Gemini returned an unreadable response.")
            val parts = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject?.get("parts")?.jsonArray
                ?: throw IllegalStateException("Gemini returned no text.")
            parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }.joinToString("").trim()
        }
    }

    private companion object {
        const val DEFAULT_MODEL = "gemini-3.8-flash"
    }
}

/** OpenAI chat-completions translator (key comes from Settings). */
class OpenAiTranslator(
    private val apiKeyProvider: () -> String?,
    private val model: String = DEFAULT_MODEL,
) : TextTranslator {

    override val id: String = "openai-translate"
    override val displayName: String = "OpenAI ($model)"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    override suspend fun translate(text: String, targetLanguage: String): String = withContext(Dispatchers.IO) {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("OpenAI API key is not configured (Settings → OpenAI).")
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", translationPrompt(targetLanguage)) }
                addJsonObject { put("role", "user"); put("content", text) }
            }
        }
        val request = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(request).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IllegalStateException("OpenAI translate failed (HTTP ${res.code}): ${body.take(200)}")
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: throw IllegalStateException("OpenAI returned an unreadable response.")
            root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
                ?.trim()
                ?: throw IllegalStateException("OpenAI returned no text.")
        }
    }

    private companion object {
        const val DEFAULT_MODEL = "gpt-4o-mini"
    }
}
