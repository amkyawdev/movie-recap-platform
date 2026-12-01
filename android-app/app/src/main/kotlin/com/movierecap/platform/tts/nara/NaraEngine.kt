package com.movierecap.platform.tts.nara

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.ByteArrayOutputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * On-device inference for Nara Mini v1 (Kokoro architecture, Apache-2.0).
 *
 * Port of the reference pipeline:
 *   tokens + style -> encoder -> (durations, prosody, text)
 *   repeat prosody/text by durations -> decoder(prosody, text, style) -> 24 kHz PCM
 *
 * Both graphs are INT8/fp32 ONNX files downloaded once by [NaraModelStore], so
 * synthesis itself never touches the network.
 */
class NaraEngine(private val store: NaraModelStore) : AutoCloseable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private var loadedVoice: String? = null
    private var encoder: OrtSession? = null
    private var decoder: OrtSession? = null
    var pack: NaraVoicePack? = null
        private set

    val isLoaded: Boolean get() = encoder != null && decoder != null

    suspend fun load(voiceId: String) = withContext(Dispatchers.IO) {
        if (loadedVoice == voiceId && isLoaded) return@withContext
        close()
        pack = json.decodeFromString(
            NaraVoicePack.serializer(),
            store.file(voiceId, NaraModelFile.VOICE).readText(),
        )
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        }
        encoder = env.createSession(store.file(voiceId, NaraModelFile.ENCODER).absolutePath, options)
        decoder = env.createSession(store.file(voiceId, NaraModelFile.DECODER).absolutePath, options)
        loadedVoice = voiceId
    }

    /** Renders [tokens] (from the voice pack vocabulary) to mono PCM floats. */
    fun synthesize(tokens: IntArray): FloatArray {
        val enc = encoder ?: throw IllegalStateException("Nara model is not loaded")
        val dec = decoder ?: throw IllegalStateException("Nara model is not loaded")
        val voicePack = pack ?: throw IllegalStateException("Nara voice pack is missing")
        require(tokens.isNotEmpty()) { "no tokens to synthesize" }

        val tokenTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(LongArray(tokens.size) { tokens[it].toLong() }),
            longArrayOf(1, tokens.size.toLong()),
        )
        val style = voicePack.styleFor(tokens.size)
        val styleTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(style),
            longArrayOf(1, NaraVoicePack.STYLE_DIM.toLong()),
        )

        try {
            val encoderOut = enc.run(mapOf("tokens" to tokenTensor, "style" to styleTensor))
            try {
                val durations = (encoderOut.get("durations").orElseThrow().value as OnnxTensor)
                    .longBuffer.let { buf -> LongArray(buf.remaining()).also { buf.get(it) } }
                val prosody = (encoderOut.get("prosody").orElseThrow().value as OnnxTensor)
                    .floatBuffer.let { buf -> FloatArray(buf.remaining()).also { buf.get(it) } }
                val text = (encoderOut.get("text").orElseThrow().value as OnnxTensor)
                    .floatBuffer.let { buf -> FloatArray(buf.remaining()).also { buf.get(it) } }

                val frames = durations.sum().toInt()
                if (frames <= 0) throw IllegalStateException("model produced no frames")

                // [1, 640, N] and [1, 512, N] -> [1, 640, frames], [1, 512, frames]
                val prosodyExpanded = repeatByDuration(prosody, durations, channels = 640, frames = frames)
                val textExpanded = repeatByDuration(text, durations, channels = 512, frames = frames)

                val prosodyTensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(prosodyExpanded),
                    longArrayOf(1, 640, frames.toLong()),
                )
                val textTensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(textExpanded),
                    longArrayOf(1, 512, frames.toLong()),
                )
                try {
                    val decoderOut = dec.run(
                        mapOf("prosody" to prosodyTensor, "text" to textTensor, "style" to styleTensor),
                    )
                    decoderOut.use { out ->
                        val audio = (out.get("audio").orElseThrow().value as OnnxTensor)
                            .floatBuffer.let { buf -> FloatArray(buf.remaining()).also { buf.get(it) } }
                        return audio
                    }
                } finally {
                    prosodyTensor.close()
                    textTensor.close()
                }
            } finally {
                encoderOut.close()
            }
        } finally {
            tokenTensor.close()
            styleTensor.close()
        }
    }

    /** Kokoro expands token-time features to frame-time by repeating each token. */
    private fun repeatByDuration(src: FloatArray, durations: LongArray, channels: Int, frames: Int): FloatArray {
        val tokenCount = durations.size
        require(src.size >= channels * tokenCount) { "unexpected encoder output size" }
        val out = FloatArray(channels * frames)
        var frame = 0
        for (token in 0 until tokenCount) {
            val repeat = durations[token].toInt()
            for (r in 0 until repeat) {
                if (frame >= frames) break
                for (c in 0 until channels) {
                    out[c * frames + frame] = src[c * tokenCount + token]
                }
                frame++
            }
        }
        return out
    }

    /** 16-bit mono WAV wrapper for the PCM the model returns. */
    fun toWav(audio: FloatArray, sampleRate: Int = 24_000): ByteArray {
        val pcm = ByteArray(audio.size * 2)
        for (i in audio.indices) {
            val v = (audio[i].coerceIn(-1f, 1f) * 32767f).toInt()
            pcm[i * 2] = (v and 0xFF).toByte()
            pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        val header = ByteArrayOutputStream().apply {
            fun ascii(s: String) = write(s.toByteArray())
            fun le32(v: Int) = write(byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()))
            fun le16(v: Int) = write(byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte()))
            ascii("RIFF"); le32(36 + pcm.size); ascii("WAVE")
            ascii("fmt "); le32(16); le16(1); le16(1); le32(sampleRate); le32(sampleRate * 2); le16(2); le16(16)
            ascii("data"); le32(pcm.size)
        }.toByteArray()
        return header + pcm
    }

    override fun close() {
        runCatching { encoder?.close() }
        runCatching { decoder?.close() }
        encoder = null
        decoder = null
        loadedVoice = null
    }
}
