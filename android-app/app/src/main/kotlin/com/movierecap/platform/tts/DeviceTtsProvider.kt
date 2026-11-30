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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * On-device TTS using the platform Android [TextToSpeech] engine.
 *
 * - Speed and pitch genuinely map to `setSpeechRate` / `setPitch`.
 * - Myanmar speakers are the voices the OS exposes for the `my` locale; if the
 *   device has no Burmese voice installed this provider reports an empty list
 *   and the UI must say so — we never fabricate voices.
 * - Output is written to a WAV/WAV header-less PCM file inside the app cache;
 *   callers copy/save it where they need.
 */
class DeviceTtsProvider(private val context: Context) : TtsProvider {

    override val providerId: String = "device"
    override val displayName: String = "On-device (system TTS)"
    override val supportsSpeed: Boolean = true
    override val supportsPitch: Boolean = true

    override suspend fun myanmarVoices(): List<TtsVoice> {
        val tts = awaitReady()
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            val voices = runCatching { tts.voices }.getOrNull().orEmpty()
            voices
                .mapNotNull { v -> voiceToTts(v) }
                .filter { it.isMyanmar }
        }.also { teardown(tts) }
    }

    override suspend fun synthesize(settings: TtsSettings, text: String): ByteArray {
        val tts = awaitReady()
        try {
            if (settings.voiceId.isNotEmpty()) {
                val target = runCatching { tts.voices.orEmpty().find { it.name == settings.voiceId } }.getOrNull()
                if (target != null) tts.voice = target
            }
            tts.setSpeechRate(settings.speed.coerceIn(0.1f, 2f))
            tts.setPitch(settings.pitch.coerceIn(0.1f, 2f))

            val file = File.createTempFile("tts_", ".wav", context.cacheDir)
            val utteranceId = UUID.randomUUID().toString()
            return synthesizeToFile(tts, text, file, utteranceId)
        } finally {
            teardown(tts)
        }
    }

    private fun voiceToTts(voice: Voice): TtsVoice? {
        val loc = voice.locale ?: return null
        return TtsVoice(
            id = voice.name ?: loc.toLanguageTag(),
            name = voice.name ?: loc.displayName,
            labels = mapOf("language" to loc.language, "locale" to loc.toLanguageTag()),
        )
    }

    private suspend fun awaitReady(): TextToSpeech = suspendCancellableCoroutine { cont ->
        var tts: TextToSpeech? = null
        val created = TextToSpeech(context) { status ->
            val engine = tts
            if (status == TextToSpeech.SUCCESS && engine != null) {
                cont.resume(engine)
            } else {
                cont.resumeWithException(TtsException("System TTS failed to initialise (status $status)"))
                engine?.let { teardown(it) }
            }
        }
        tts = created
        cont.invokeOnCancellation {
            created.shutdown()
        }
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

            override fun onError(utteranceId: String?) {
                cont.resumeWithException(TtsException("System TTS synthesis failed"))
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?, errorCode: Int) {
                cont.resumeWithException(TtsException("System TTS synthesis failed (code $errorCode)"))
            }
        })
        val result = tts.synthesizeToFile(text, Bundle(), file, expectedUtteranceId)
        if (result != TextToSpeech.SUCCESS) {
            cont.resumeWithException(TtsException("TTS could not start synthesis (code $result)"))
        }
    }

    private fun teardown(tts: TextToSpeech) {
        runCatching { tts.stop() }
        runCatching { tts.shutdown() }
    }
}