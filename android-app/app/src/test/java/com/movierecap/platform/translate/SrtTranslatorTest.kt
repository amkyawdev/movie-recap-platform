package com.movierecap.platform.translate

import com.movierecap.platform.editor.srt.SrtCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SrtTranslatorTest {

    private val cues = listOf(
        SrtCue(1, 0, 1_000, "Hello"),
        SrtCue(2, 1_000, 2_000, "How are you"),
        SrtCue(3, 2_000, 3_000, "Goodbye"),
    )

    /** Echoes a marker so we can see which path (batch or per-cue) was used. */
    private class Fake(private val numberedAnswers: Boolean = true) : TextTranslator {
        var calls = 0
        override val id = "fake"
        override val displayName = "Fake"
        override suspend fun translate(text: String, targetLanguage: String): String {
            calls++
            if (!numberedAnswers) return "RAW:$text"
            return text.lineSequence().joinToString("\n") { line ->
                val parts = line.split("|", limit = 2)
                if (parts.size == 2) "${parts[0]}|[${targetLanguage}]${parts[1]}" else "[$targetLanguage]$line"
            }
        }
    }

    @Test
    fun `batch input is numbered one line per cue`() {
        assertEquals("1|Hello\n2|How are you\n3|Goodbye", SrtTranslator.buildBatch(cues))
    }

    @Test
    fun `numbered answer is parsed in order`() {
        assertEquals(listOf("a", "b"), SrtTranslator.parseBatch("1|a\n2|b", 2))
        assertEquals(listOf("a", "b"), SrtTranslator.parseBatch("  1) a\n2: b ", 2))
    }

    @Test
    fun `incomplete answer is rejected instead of shifting cues`() {
        assertNull(SrtTranslator.parseBatch("1|a", 2))
        assertNull(SrtTranslator.parseBatch("1|a\n3|c", 2))
        assertNull(SrtTranslator.parseBatch("no numbering", 2))
    }

    @Test
    fun `cues are translated in one batch and keep their timings`() = kotlinx.coroutines.runBlocking {
        val fake = Fake()
        val out = SrtTranslator.translateCues(cues, fake, "my")
        assertEquals(1, fake.calls)
        assertEquals(listOf("[my]Hello", "[my]How are you", "[my]Goodbye"), out.map { it.text })
        assertEquals(cues.map { it.startMs to it.endMs }, out.map { it.startMs to it.endMs })
    }

    @Test
    fun `unparseable batch falls back to one request per cue`() = kotlinx.coroutines.runBlocking {
        val fake = Fake(numberedAnswers = false)
        val out = SrtTranslator.translateCues(cues, fake, "en")
        assertEquals(1 + cues.size, fake.calls)
        assertEquals(listOf("RAW:Hello", "RAW:How are you", "RAW:Goodbye"), out.map { it.text })
    }

    @Test
    fun `translator factory prefers gemini then openai`() {
        assertEquals("gemini-translate", TranslatorFactory.resolve("g", "o").id)
        assertEquals("openai-translate", TranslatorFactory.resolve(null, "o").id)
        assertEquals("none", TranslatorFactory.resolve(null, null).id)
    }
}
