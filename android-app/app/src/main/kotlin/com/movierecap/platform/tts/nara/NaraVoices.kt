package com.movierecap.platform.tts.nara

import kotlinx.serialization.Serializable

/** One preset voice of the Nara Mini v1 model (Apache-2.0). */
data class NaraVoice(val id: String, val displayName: String)

enum class NaraModelFile(val fileName: String, val minBytes: Long) {
    ENCODER("encoder.onnx", 40_000_000L),
    DECODER("decoder.onnx", 40_000_000L),
    VOICE("voice.json", 1_000L),
}

object NaraVoices {

    private const val BASE = "https://huggingface.co/YeeNyunn/nara-mini-v1/resolve/main/onnx"

    val all: List<NaraVoice> = listOf(
        // Display names are the operator's Burmese personas; the ids stay as the
        // model's folder names (shoon/thazin/ko-banyar/htet-myat).
        NaraVoice("shoon", "မြူနှင်းနွယ်"),
        NaraVoice("thazin", "ကျူးလွန်းသီ"),
        NaraVoice("ko-banyar", "ဦးလှိုင်ဘွား"),
        NaraVoice("htet-myat", "စွမ်းနိုင်ဇော်"),
    )

    fun url(voiceId: String, file: NaraModelFile): String = "$BASE/$voiceId/${file.fileName}"

    fun byId(voiceId: String): NaraVoice? = all.firstOrNull { it.id == voiceId }
}

/**
 * `voice.json` shipped per voice: length-bin style vectors plus the phoneme
 * vocabulary the model expects. Pure data, so it is parsed once per session.
 */
@Serializable
data class NaraVoicePack(
    val voice: String = "",
    val sample_rate: Int = 24_000,
    val centers: List<Int> = emptyList(),
    val styles: List<List<Float>> = emptyList(),
    val vocab: Map<String, Int> = emptyMap(),
) {
    /** Style vector of the length bin closest to [tokenCount] (Kokoro style). */
    fun styleFor(tokenCount: Int): FloatArray {
        if (styles.isEmpty()) return FloatArray(STYLE_DIM)
        val idx = centers.indices.minByOrNull { kotlin.math.abs(centers[it] - tokenCount) } ?: 0
        val row = styles.getOrNull(idx) ?: styles.first()
        return FloatArray(STYLE_DIM) { i -> row.getOrElse(i) { 0f } }
    }

    /** Token ids for a phoneme string; unknown symbols are skipped. */
    fun tokenize(phonemes: String): IntArray {
        val out = ArrayList<Int>(phonemes.length)
        for (ch in phonemes) {
            vocab[ch.toString()]?.let { out.add(it) }
        }
        return out.toIntArray()
    }

    companion object {
        const val STYLE_DIM = 256
    }
}
