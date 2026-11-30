package com.movierecap.platform.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptImporterTest {

    private val srt = """
        1
        00:00:01,000 --> 00:00:03,000
        မင်္ဂလာပါ

        2
        00:00:04,000 --> 00:00:06,000
        နေကောင်းလား
    """.trimIndent()

    @Test
    fun `srt contributes its cue text`() {
        val imported = ScriptImporter.fromFileContent(srt)
        assertEquals(2, imported.cueCount)
        assertEquals("မင်္ဂလာပါ\nနေကောင်းလား", imported.text)
        assertEquals("Loaded 2 subtitle cues", imported.message)
    }

    @Test
    fun `plain text file is used verbatim`() {
        val imported = ScriptImporter.fromFileContent("  ဒါက ဇာတ်ညွှန်း စာသား ပါ။  \n")
        assertEquals(0, imported.cueCount)
        assertEquals("ဒါက ဇာတ်ညွှန်း စာသား ပါ။", imported.text)
        assertEquals("Loaded as plain text", imported.message)
    }

    @Test
    fun `empty file reports it instead of producing empty text`() {
        val imported = ScriptImporter.fromFileContent("   \n\t ")
        assertTrue(imported.text.isEmpty())
        assertEquals("The file was empty.", imported.message)
    }

    @Test
    fun `broken srt falls back to plain text`() {
        val imported = ScriptImporter.fromFileContent("00:00 --> oops\nno cues here")
        assertEquals(0, imported.cueCount)
        assertTrue(imported.text.contains("no cues here"))
    }
}
