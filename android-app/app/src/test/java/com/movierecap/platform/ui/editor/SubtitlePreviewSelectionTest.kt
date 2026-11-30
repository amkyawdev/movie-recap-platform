package com.movierecap.platform.ui.editor

import com.movierecap.platform.editor.srt.SrtCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitlePreviewSelectionTest {

    private val cues = listOf(
        SrtCue(1, 0, 2_000, "first"),
        SrtCue(2, 3_000, 5_000, "second"),
    )

    @Test
    fun `no cues means nothing is drawn`() {
        assertNull(activeCueAt(emptyList(), 1_000))
    }

    @Test
    fun `cue is shown from its start time`() {
        assertEquals("first", activeCueAt(cues, 0)?.text)
    }

    @Test
    fun `cue disappears at its end time`() {
        assertNull(activeCueAt(cues, 2_000))
    }

    @Test
    fun `gap between cues draws nothing`() {
        assertNull(activeCueAt(cues, 2_500))
    }

    @Test
    fun `second cue is shown inside its window`() {
        assertEquals("second", activeCueAt(cues, 4_999)?.text)
    }

    @Test
    fun `time past the last cue draws nothing`() {
        assertNull(activeCueAt(cues, 9_000))
    }

    @Test
    fun `overlapping cues prefer the first in timeline order`() {
        val overlapping = listOf(SrtCue(1, 0, 3_000, "a"), SrtCue(2, 1_000, 4_000, "b"))
        assertEquals("a", activeCueAt(overlapping, 2_000)?.text)
    }
}
