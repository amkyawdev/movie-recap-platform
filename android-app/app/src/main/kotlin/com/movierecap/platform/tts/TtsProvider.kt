package com.movierecap.platform.tts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * TTS voice metadata. A voice is only ever surfaced by a provider if the
 * provider legitimately exposes it for the target language.
 */
data class TtsVoice(
    val id: String,
    val name: String,
    val labels: Map<String, String> = emptyMap(),
) {
    val isMyanmar: Boolean get() = MyanmarVoices.isMyanmar(labels)
}

/** Force/voice settings passed through to a provider when it supports them. */
data class TtsSettings(
    val voiceId: String,
    val speed: Float = 1f,
    val pitch: Float = 1f,
)

/**
 * Provider abstraction for Text-to-Speech.
 *
 * A provider returns Myanmar speaker profiles ONLY when the connected account
 * actually has Myanmar-capable voices; otherwise [myanmarVoices] returns empty
 * and callers must surface that clearly instead of inventing voices.
 */
interface TtsProvider {
    val providerId: String
    val displayName: String
    val supportsSpeed: Boolean
    val supportsPitch: Boolean

    /** Myanmar-capable voices for the current account/config; empty when none. */
    suspend fun myanmarVoices(): List<TtsVoice>

    /** Synthesize [text] to PCM/WAV bytes (throws [TtsException] on failure). */
    suspend fun synthesize(settings: TtsSettings, text: String): ByteArray
}

class TtsException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Optional capability for providers that can enumerate their whole voice list,
 * not just the Burmese subset. Used by the on-device provider so the UI can
 * still offer a narrator choice when the device has no Burmese voice installed.
 */
interface VoiceCatalogProvider {
    suspend fun voices(): List<TtsVoice>
}

/** Pure helpers for recognising Myanmar/Burmese voice tags — no fabricated data. */
object MyanmarVoices {
    // Provider label tags that denote the Burmese language. Keys and values are
    // lower-cased before comparison because providers are not consistent here.
    private val keys = setOf("language", "lang", "locale", "bcl", "dialect", "accent")
    // Both ISO-639-1 (`my`) and ISO-639-3 (`mya`) codes are recognized, since
    // provider tags are inconsistent (HuggingFace MMS uses `mya`).
    private val myanmarValues = setOf("my", "mya", "my-myanmar", "myanmar", "burmese", "my_mm", "my-mm")

    fun normalize(tag: String?): String = tag?.trim()?.lowercase() ?: ""

    fun isMyanmarTag(value: String?): Boolean = normalize(value) in myanmarValues

    /** True if any of the label values (or a bare tag at the `language` key) is Burmese. */
    fun isMyanmar(labels: Map<String, String>): Boolean {
        if (labels.isEmpty()) return false
        for ((k, v) in labels) {
            if (normalize(k) in keys && isMyanmarTag(v)) return true
            if (isMyanmarTag(v)) return true
        }
        return false
    }

    fun filterMyanmar(voices: List<TtsVoice>): List<TtsVoice> = voices.filter { it.isMyanmar }
}

/**
 * Parses the ElevenLabs `/v1/voices` response into [TtsVoice] values.
 * Kept pure so the shape and Myanmar filtering are unit-testable without
 * network access. ElevenLabs labels Burmese as `"bcl": "Bcl"` (bcl = Burmese,
 * Carthay New) and `"language"`/`"locale"` when set.
 */
object ElevenLabsVoicesParser {

    fun parseVoices(json: String): List<TtsVoice> {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyList()
        val voices = root["voices"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        return voices.mapNotNull { it ->
            val obj = (it as? JsonObject) ?: return@mapNotNull null
            val id = obj["voice_id"] as? JsonPrimitive ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content ?: "Untitled"
            val labels = (obj["labels"] as? JsonObject)
                ?.mapValues { e -> (e.value as? JsonPrimitive)?.content ?: "" }
                ?: emptyMap()
            TtsVoice(id = id.content, name = name, labels = labels)
        }
    }

    fun parseMyanmar(json: String): List<TtsVoice> =
        MyanmarVoices.filterMyanmar(parseVoices(json))
}