package com.movierecap.platform.translate

import com.movierecap.platform.editor.srt.SrtCue
import com.movierecap.platform.editor.srt.SrtParser

/** A cloud translator that can turn SRT/TXT script text into another language. */
interface TextTranslator {
    val id: String
    val displayName: String

    /** Translates [text]; [targetLanguage] is an ISO-639-1 code such as `my` or `en`. */
    suspend fun translate(text: String, targetLanguage: String): String
}

/**
 * Translates subtitle cues while keeping their timings.
 *
 * Cues are sent in numbered batches to keep the number of API calls low; a
 * batch that does not come back in the requested shape is retried cue by cue so
 * a single malformed answer never corrupts the whole file. Pure apart from the
 * injected [TextTranslator], so the batching and parsing are unit-tested.
 */
object SrtTranslator {

    const val BATCH_SIZE = 20

    fun buildBatch(cues: List<SrtCue>): String =
        cues.mapIndexed { index, cue -> "${index + 1}|${cue.text.replace('\n', ' ')}" }.joinToString("\n")

    /**
     * Parses a numbered answer ("1|translated"). Returns null when the answer
     * does not contain exactly one entry per requested line, so the caller can
     * fall back instead of shifting subtitles onto the wrong cues.
     */
    fun parseBatch(answer: String, expected: Int): List<String>? {
        val parsed = LinkedHashMap<Int, String>()
        answer.lineSequence().forEach { line ->
            val match = Regex("""^\s*(\d+)\s*[|.):\-]\s?(.*)$""").find(line) ?: return@forEach
            val number = match.groupValues[1].toIntOrNull() ?: return@forEach
            val text = match.groupValues[2].trim()
            if (number in 1..expected && text.isNotEmpty()) parsed[number] = text
        }
        if (parsed.size != expected) return null
        return (1..expected).map { parsed[it] ?: return null }
    }

    suspend fun translateCues(
        cues: List<SrtCue>,
        translator: TextTranslator,
        targetLanguage: String,
    ): List<SrtCue> {
        if (cues.isEmpty()) return emptyList()
        val translated = ArrayList<String>(cues.size)
        cues.chunked(BATCH_SIZE).forEach { chunk ->
            val batch = buildBatch(chunk)
            val answer = runCatching { translator.translate(batch, targetLanguage) }.getOrNull()
            val parsed = answer?.let { parseBatch(it, chunk.size) }
            if (parsed != null) {
                translated += parsed
            } else {
                // Fall back to one request per cue for this chunk.
                chunk.forEach { cue ->
                    translated += translator.translate(cue.text, targetLanguage).trim()
                }
            }
        }
        return cues.mapIndexed { index, cue -> cue.copy(text = translated[index]) }
    }

    suspend fun translateSrt(
        raw: String,
        translator: TextTranslator,
        targetLanguage: String,
    ): String {
        val cues = SrtParser.parse(raw).cues
        if (cues.isEmpty()) throw IllegalArgumentException("No subtitle cues found in that file.")
        return SrtParser.toSrt(translateCues(cues, translator, targetLanguage))
    }

    /** Plain TXT/script text: translated as one block, line breaks preserved. */
    suspend fun translateText(
        text: String,
        translator: TextTranslator,
        targetLanguage: String,
    ): String = translator.translate(text, targetLanguage).trim()
}

/** Shown when neither a Gemini nor an OpenAI key is configured. */
object NoTranslator : TextTranslator {
    override val id: String = "none"
    override val displayName: String = "No translator configured"
    override suspend fun translate(text: String, targetLanguage: String): String =
        throw IllegalStateException("Add a Gemini or OpenAI API key in Settings to translate.")
}

object TranslatorFactory {
    /** Prefers Gemini (best Burmese quality in testing notes) then OpenAI. */
    fun resolve(geminiKey: String?, openAiKey: String?): TextTranslator = when {
        !geminiKey.isNullOrBlank() -> GeminiTranslator(apiKeyProvider = { geminiKey })
        !openAiKey.isNullOrBlank() -> OpenAiTranslator(apiKeyProvider = { openAiKey })
        else -> NoTranslator
    }
}
