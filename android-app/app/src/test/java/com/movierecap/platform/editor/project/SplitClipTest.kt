package com.movierecap.platform.editor.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitClipTest {

    private fun project() = MediaProject(id = "p", name = "P", createdAtMs = 0, updatedAtMs = 0)

    @Test
    fun splitClipAtHalfCreatesTwoContiguousClips() {
        val session = EditSession(project())
        session.addClip(ProjectClip(id = "c1", name = "c1", kind = "video", uri = "content://x", startMs = 0, trimInMs = 0, trimOutMs = 10_000))
        assertTrue(session.splitClipAtHalf("c1"))
        val clips = session.project.clips
        assertEquals(2, clips.size)
        assertEquals(5_000L, clips[0].trimOutMs)
        assertEquals(5_000L, clips[1].trimInMs)
        assertEquals(5_000L, clips[1].startMs)
    }

    @Test
    fun splitUnknownClipReturnsFalse() {
        val session = EditSession(project())
        assertFalse(session.splitClipAtHalf("nope"))
    }

    @Test
    fun splitIsUndoable() {
        val session = EditSession(project())
        session.addClip(ProjectClip(id = "c1", name = "c1", kind = "video", uri = "content://x", startMs = 0, trimInMs = 0, trimOutMs = 10_000))
        session.splitClipAtHalf("c1")
        assertEquals(2, session.project.clips.size)
        session.undo()
        assertEquals(1, session.project.clips.size)
    }
}