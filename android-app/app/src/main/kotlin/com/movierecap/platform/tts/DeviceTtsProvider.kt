package com.movierecap.platform.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Offline TTS using the platform Android [TextToSpeech] engine.
 *
 * Nothing leaves the device: the engine and its installed voice packs work with
 * no network. Burmese needs a Burmese voice pack installed in the system TTS
 * engine — [voices] reports what is actually installed and
 * [MyanmarVoices.isMyanmar] decides which of them speak Burmese, so the UI can
 * either offer them or point the user at the system settings.
 *
 * - Speed and pitch genuinely map to `setSpeechRate` / `setPitch`.
 * - Output is a WAV file (header written by the engine) inside the app cache.
 * - The engine is created once and reused; creation is serialised and never
 *   assumes the init callback arrives after the constructor returns.
 */
class DeviceTtsProvider(private val context: Context) : TtsProvider, VoiceCatalogProvider {

    override val providerId: String = "device"
    override val displayName: String = "On-device (offline)"
    override val supportsSpeed: Boolean = true
    override val supportsPitch: Boolean = true

    private val engineLock = Mutex()

    @Volatile
    private var engine: TextToSpeech? = null

    override suspend fun myanmarVoices(): List<TtsVoice> =
        MyanmarVoices.filterMyanmar(voices())

    override suspend fun voices(): List<TtsVoice> = withContext(Dispatchers.IO) {
        val tts = ensureEngine()
        runCatching { tts.voices }.getOrNull().orEmpty()
            .mapNotNull { it.toTtsVoice() }
            .sortedWith(compareByDescending<TtsVoice> { it.isMyanmar }.thenBy { it.labels["locale"] ?: it.name })
    }

    override suspend fun synthesize(settings: TtsSettings, text: String): ByteArray =
        withContext(Dispatchers.IO) {
            val tts = ensureEngine()
            applyVoice(tts, settings.voiceId)
            runCatching { tts.setSpeechRate(settings.speed.coerceIn(0.1f, 2f)) }
            runCatching { tts.setPitch(settings.pitch.coerceIn(0.1f, 2f)) }

            val file = File.createTempFile("tts_", ".wav", context.cacheDir)
            try {
                synthesizeToFile(tts, text, file, UUID.randomUUID().toString())
            } finally {
                runCatching { file.delete() }
            }
        }

    /**
     * Selects the requested voice; when it is missing (or rejected by the
     * engine) falls back to the Burmese locale so the caller gets a clear
     * "missing data" error instead of silently speaking with the wrong voice.
     */
    private fun applyVoice(tts: TextToSpeech, voiceId: String) {
        val target = voiceId.takeIf { it.isNotBlank() }?.let { id ->
            runCatching { tts.voices?.firstOrNull { it.name == id } }.getOrNull()
        }
        if (target != null && runCatching { tts.voice = target }.isSuccess) return

        val status = runCatching { tts.setLanguage(BURMESE) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (status == TextToSpeech.LANG_MISSING_DATA || status == TextToSpeech.LANG_NOT_SUPPORTED) {
            throw TtsException(
                "No Burmese voice data on this device. Open Android Settings → Text-to-speech and install a Burmese voice, or pick another installed voice.",
            )
        }
    }

    private fun Voice.toTtsVoice(): TtsVoice? {
        val loc = locale ?: return null
        val tag = loc.toLanguageTag()
        val quality = when (quality) {
            Voice.QUALITY_VERY_HIGH -> "very high"
            Voice.QUALITY_HIGH -> "high"
            Voice.QUALITY_NORMAL -> "normal"
            Voice.QUALITY_LOW -> "low"
            else -> "unknown"
        }
        return TtsVoice(
            id = name ?: tag,
            name = loc.displayName.replaceFirstChar { it.uppercase() } + " · " + quality,
            labels = mapOf(
                "language" to loc.language,
                "locale" to tag,
                "quality" to quality,
                "offline" to (!isNetworkConnectionRequired).toString(),
            ),
        )
    }

    private suspend fun ensureEngine(): TextToSpeech {
        engine?.let { return it }
        return engineLock.withLock {
            engine ?: createEngine().also { engine = it }
        }
    }

    /**
     * Creates the engine and waits for the init status through a deferred
     * value. The platform may invoke the init listener before the constructor
     * returns, so the result is never read from a variable assigned after it.
     */
    private suspend fun createEngine(): TextToSpeech = withContext(Dispatchers.Main) {
        val status = CompletableDeferred<Int>()
        val tts = TextToSpeech(context.applicationContext) { s -> status.complete(s) }
        val result = status.await()
        if (result != TextToSpeech.SUCCESS) {
            runCatching { tts.shutdown() }
            throw TtsException("System TTS failed to initialise (status $result)")
        }
        tts
    }

    private suspend fun synthesizeToFile(
        tts: TextToSpeech,
        text: String,
        file: File,
        expectedUtteranceId: String,
    ): ByteArray = suspendCancellableCoroutine { cont ->
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                if (utteranceId != expectedUtteranceId) return
                val bytes = runCatching { file.readBytes() }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    cont.resume(bytes)
                } else {
                    cont.resumeWithException(TtsException("TTS produced an empty audio file"))
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == expectedUtteranceId) {
                    cont.resumeWithException(TtsException("System TTS synthesis failed"))
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == expectedUtteranceId) {
                    cont.resumeWithException(TtsException("System TTS synthesis failed (code $errorCode)"))
                }
            }
        })
        val result = runCatching { tts.synthesizeToFile(text, Bundle(), file, expectedUtteranceId) }
            .getOrElse { e -> cont.resumeWithException(TtsException("TTS could not start: ${e.message}", e)); return@suspendCancellableCoroutine }
        if (result != TextToSpeech.SUCCESS) {
            cont.resumeWithException(TtsException("TTS could not start synthesis (code $result)"))
        }
    }

    private companion object {
        val BURMESE: Locale = Locale.forLanguageTag("my-MM")
    }
}
