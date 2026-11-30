package com.movierecap.platform.editor.srt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtParserTest {

    @Test
    fun parsesStandardSrt() {
        val src = """
            1
            00:00:01,000 --> 00:00:04,000
            Hello world

            2
            00:00:05,500 --> 00:00:08,250
            Second line
            multi-line cue
        """.trimIndent()
        val result = SrtParser.parse(src)
        assertEquals(0, result.skipped)
        assertEquals(2, result.cues.size)
        assertEquals(1_000L, result.cues[0].startMs)
        assertEquals(4_000L, result.cues[0].endMs)
        assertEquals("Hello world", result.cues[0].text)
        assertEquals("Second line\nmulti-line cue", result.cues[1].text)
        assertEquals(5_500L, result.cues[1].startMs)
    }

    @Test
    fun toleratesCrlfAndBom() {
        val src = "\uFEFF1\r\n00:00:01,000 --> 00:00:02,000\r\nBom cue\r\n"
        val result = SrtParser.parse(src)
        assertEquals(1, result.cues.size)
        assertEquals("Bom cue", result.cues[0].text)
    }

    @Test
    fun toleratesMissingCueNumberAndWebvttDot() {
        val src = """
            00:00:01.000 --> 00:00:02.000
            No number
        """.trimIndent()
        val result = SrtParser.parse(src)
        assertEquals(1, result.cues.size)
        assertEquals(1_000L, result.cues[0].startMs)
        assertEquals(2_000L, result.cues[0].endMs)
    }

    @Test
    fun skipsMalformedBlocks() {
        val src = """
            1
            no timestamp here

            2
            00:00:03,000 --> 00:00:01,000
            end before start — invalid

            3
            00:00:05,000 --> 00:00:06,000
            ok
        """.trimIndent()
        val result = SrtParser.parse(src)
        assertEquals(1, result.cues.size)
        assertEquals("ok", result.cues[0].text)
        assertTrue(result.skipped >= 2)
    }

    @Test
    fun formatsBackToValidSrt() {
        val cues = listOf(
            SrtCue(1, 1000, 3000, "first"),
            SrtCue(2, 4000, 6000, "second "),
        )
        val encoded = SrtParser.toSrt(cues)
        val roundTrip = SrtParser.parse(encoded)
        assertEquals(2, roundTrip.cues.size)
        assertEquals("first", roundTrip.cues[0].text)
        // Re-export renumbers sequentially.
        assertTrue(encoded.startsWith("1\n00:00:01,000 --> 00:00:03,000\nfirst"))
    }

    @Test
    fun sortsCuesByStartTime() {
        val src = """
            9
            00:00:10,000 --> 00:00:11,000
            later

            1
            00:00:01,000 --> 00:00:02,000
            earlier
        """.trimIndent()
        val cues = SrtParser.parse(src).cues
        assertEquals("earlier", cues[0].text)
        assertEquals("later", cues[1].text)
    }

    @Test
    fun timeParsingEdgeCases() {
        assertNull(SrtTime.parse("bogus"))
        assertNull(SrtTime.parse("0"))
        assertNull(SrtTime.parse("00:61:00,000"))
        assertEquals(62_500L, SrtTime.parse("00:01:02.500"))
        assertEquals(61_000L, SrtTime.parse("00:01:01,000"))
        assertEquals(3_661_000L, SrtTime.parse("01:01:01,000"))
    }
}