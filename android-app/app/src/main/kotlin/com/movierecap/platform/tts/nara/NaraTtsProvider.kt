package com.movierecap.platform.tts.nara

import android.content.Context
import com.movierecap.platform.tts.TtsException
import com.movierecap.platform.tts.TtsProvider
import com.movierecap.platform.tts.TtsSettings
import com.movierecap.platform.tts.TtsVoice
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Offline Burmese TTS on the Nara Mini v1 model (Apache-2.0, four preset
 * voices). The graphs are fetched once per voice, then every synthesis runs
 * fully on-device: no network, no API key.
 */
class NaraTtsProvider(
    private val context: Context,
    val store: NaraModelStore = NaraModelStore(context),
) : TtsProvider {

    override val providerId: String = "nara"
    override val displayName: String = "Nara (offline)"
    override val supportsSpeed: Boolean = false
    override val supportsPitch: Boolean = false

    private val engine = NaraEngine(store)
    private val lexicon: NaraLexicon by lazy { loadLexicon(context) }

    override suspend fun myanmarVoices(): List<TtsVoice> = NaraVoices.all.map {
        TtsVoice(id = it.id, name = it.displayName, labels = mapOf("language" to "my", "offline" to "true"))
    }

    fun isDownloaded(voiceId: String): Boolean = store.isReady(voiceId)

    fun isBundled(voiceId: String): Boolean = store.isBundled(voiceId)

    suspend fun download(voiceId: String, onProgress: (Float) -> Unit): Boolean =
        store.ensureDownloaded(voiceId, onProgress)

    override suspend fun synthesize(settings: TtsSettings, text: String): ByteArray =
        withContext(Dispatchers.IO) {
            val voiceId = settings.voiceId.takeIf { it.isNotBlank() }
                ?: throw TtsException("Pick one of the four Nara voices first.")
            if (!store.isReady(voiceId)) {
                throw TtsException("${NaraVoices.byId(voiceId)?.displayName ?: voiceId} is not downloaded yet.")
            }
            if (text.isBlank()) throw TtsException("Type or import some text first.")
            engine.load(voiceId)
            val pack = engine.pack ?: throw TtsException("The Nara voice pack could not be read.")
            val tokens = NaraG2p.tokenize(text, lexicon, pack)
            if (tokens.isEmpty()) throw TtsException("That text has no Burmese syllables to speak.")
            val audio = engine.synthesize(tokens)
            engine.toWav(audio, pack.sample_rate)
        }

    fun release() = engine.close()

    private fun loadLexicon(context: Context): NaraLexicon {
        val exceptions = context.assets.open("nara/lexicon_exceptions.tsv").bufferedReader().use { it.readText() }
        val mined = context.assets.open("nara/mined_rules.tsv").bufferedReader().use { it.readText() }
        return NaraLexicon.parse(exceptions, mined)
    }
}
