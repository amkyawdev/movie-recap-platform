package com.movierecap.platform.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsProviderTest {

    @Test
    fun recognizesMyanmarTags() {
        assertTrue(MyanmarVoices.isMyanmarTag("my"))
        assertTrue(MyanmarVoices.isMyanmarTag("my_MM"))
        assertTrue(MyanmarVoices.isMyanmarTag("Burmese"))
        assertFalse(MyanmarVoices.isMyanmarTag("en"))
        assertFalse(MyanmarVoices.isMyanmarTag("ja"))
    }

    @Test
    fun filtersVoicesByLabels() {
        val voices = listOf(
            TtsVoice("v1", "English A", mapOf("language" to "en")),
            TtsVoice("v2", "Myanmar A", mapOf("bcl" to "my")),
            TtsVoice("v3", "Burmese B", mapOf("language" to "my", "locale" to "my_MM")),
            TtsVoice("v4", "Japanese", mapOf("language" to "ja")),
            TtsVoice("v5", "No labels"),
        )
        val myanmar = MyanmarVoices.filterMyanmar(voices)
        assertEquals(listOf("v2", "v3"), myanmar.map { it.id })
    }

    @Test
    fun parsesElevenLabsVoicesAndFiltersMyanmar() {
        // Burmese on ElevenLabs is exposed as a "bcl" label ("Burmese Carthay New").
        val json = """
            {"voices":[
              {"voice_id":"a1","name":"Rachel","labels":{"accent":"american","bcl":"en-us","language":"en"}},
              {"voice_id":"m1","name":"Naw Aye","labels":{"bcl":"my","language":"my"}},
              {"voice_id":"m2","name":"Myanmar Male","labels":{"bcl":"burmese"}}
            ]}
        """.trimIndent()
        val parsed = ElevenLabsVoicesParser.parseVoices(json)
        assertEquals(3, parsed.size)
        val myanmar = ElevenLabsVoicesParser.parseMyanmar(json)
        assertEquals(listOf("m1", "m2"), myanmar.map { it.id })
    }

    @Test
    fun emptyMyanmarMeansUnsupported() {
        val json = """{"voices":[]}"""
        assertTrue(ElevenLabsVoicesParser.parseMyanmar(json).isEmpty())
        // A provider that cannot fetch voices must report zero Myanmar voices,
        // never a fabricated speaker profile.
        assertTrue(MyanmarVoices.filterMyanmar(emptyList()).isEmpty())
    }

    @Test
    fun settingsDefaultsAreReasonable() {
        val s = TtsSettings(voiceId = "v")
        assertEquals(1f, s.speed)
        assertEquals(1f, s.pitch)
    }

    @Test
    fun huggingFaceFreeMyanmarModelIsRealAndOnly() {
        // The single free serverless Myanmar TTS model the app may call.
        assertTrue(FreeTtsModels.isKnownModel("facebook/mms-tts-mya"))
        // Unknown or private models must never be advertised/downloaded.
        assertFalse(FreeTtsModels.isKnownModel("someone/private-model"))
        assertFalse(FreeTtsModels.isKnownModel("suno/bark"))
        val voices = FreeTtsModels.myanmarVoices()
        assertEquals(listOf("facebook/mms-tts-mya"), voices.map { it.id })
        assertTrue(voices.all { it.isMyanmar })
    }

    @Test
    fun huggingFaceProviderGatesVoicesOnToken() {
        // Without a token, provider reports zero voices (honest unsupported),
        // exactly as the UI needs to show rather than fabricating speakers.
        val provider = HuggingFaceTtsProvider(tokenProvider = { null })
        val voices = kotlinx.coroutines.runBlocking { provider.myanmarVoices() }
        assertTrue(voices.isEmpty())
        assertFalse(provider.supportsSpeed)
        assertFalse(provider.supportsPitch)
    }
}