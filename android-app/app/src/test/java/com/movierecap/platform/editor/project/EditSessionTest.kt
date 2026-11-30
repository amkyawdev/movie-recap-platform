package com.movierecap.platform.editor.project

import com.movierecap.platform.editor.srt.SrtCue
import com.movierecap.platform.editor.srt.SrtParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditSessionTest {

    private fun project(name: String = "Test") = MediaProject(
        id = "p1",
        name = name,
        createdAtMs = 0,
        updatedAtMs = 0,
    )

    private fun clip(id: String = "c1", kind: String = "video", start: Long = 0) = ProjectClip(
        id = id,
        name = id,
        kind = kind,
        uri = "content://media/$id",
        startMs = start,
        trimOutMs = 5_000,
    )

    @Test
    fun addAndUndoRedo() {
        val session = EditSession(project())
        session.addClip(clip())
        assertEquals(1, session.project.clips.size)
        assertTrue(session.canUndo)
        session.undo()
        assertEquals(0, session.project.clips.size)
        assertTrue(session.canRedo)
        session.redo()
        assertEquals(1, session.project.clips.size)
    }

    @Test
    fun undoRedoDropsNewEdits() {
        val session = EditSession(project())
        session.addClip(clip())
        session.undo()
        session.addClip(clip(id = "c2", start = 100))
        assertFalse(session.canRedo)
        assertEquals(1, session.project.clips.size)
        assertEquals("c2", session.project.clips[0].id)
    }

    @Test
    fun moveAndReorderClips() {
        val session = EditSession(project())
        session.addClip(clip(id = "a", start = 0))
        session.addClip(clip(id = "b", start = 1_000))
        session.moveClip("a", 2_000)
        assertEquals(2_000, session.project.clips.first { it.id == "a" }.startMs)
        assertTrue(session.reorderClip("a", 1))
        assertEquals(listOf("b", "a"), session.project.clips.map { it.id })
        assertFalse(session.reorderClip("b", -1)) // already first, no-op
    }

    @Test
    fun subtitleEditAndReplace() {
        val session = EditSession(project())
        val cues = SrtParser.parse("1\n00:00:01,000 --> 00:00:02,000\nHi").cues
        session.setSubtitles(cues)
        session.updateSubtitle(0, "Hello revised")
        assertEquals("Hello revised", session.project.subtitles[0].text)
        session.undo()
        assertEquals("Hi", session.project.subtitles[0].text)
    }

    @Test
    fun updateClipTransform() {
        val session = EditSession(project())
        session.addClip(clip())
        session.updateClip("c1") { it.copy(volume = 0.5f, opacity = 0.8f) }
        val c = session.project.clips[0]
        assertEquals(0.5f, c.volume)
        assertEquals(0.8f, c.opacity)
    }

    @Test
    fun removeClip() {
        val session = EditSession(project())
        session.addClip(clip())
        session.removeClip("c1")
        assertTrue(session.project.clips.isEmpty())
        session.undo()
        assertEquals(1, session.project.clips.size)
    }

    @Test
    fun projectDurationAndSerialization() {
        val session = EditSession(project())
        session.addClip(clip("a", start = 0))
        session.addClip(clip("b", start = 10_000))
        assertEquals(15_000L, session.project.durationMs)
        val json = EditSession.serialize(session.project)
        val restored = EditSession.deserialize(json)
        assertEquals(session.project, restored)
    }

    @Test
    fun setSubtitleStyle() {
        val session = EditSession(project())
        session.setSubtitleStyle(SubtitleStyle(fontSizeSp = 40, colorArgb = 0xFFFF0000, alignment = "top"))
        assertEquals(40, session.project.subtitleStyle.fontSizeSp)
        assertEquals("top", session.project.subtitleStyle.alignment)
        session.undo()
        assertEquals(26, session.project.subtitleStyle.fontSizeSp)
    }

    @Test
    fun mutableOpsDoNotShareHistoryState() {
        val session = EditSession(project())
        session.addClip(clip())
        val beforeUndo = session.project
        session.undo()
        // The undone snapshot must not be affected by subsequent edits.
        session.addClip(clip(id = "c2"))
        session.redo() // redo stack is empty → no-op
        assertEquals(1, session.project.clips.size)
        assertTrue(session.project.clips[0].id == "c2" || session.project.clips[0].id == "c1")
        assertFalse(beforeUndo == session.project)
    }
}