package com.movierecap.platform.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderStateMachineTest {

    @Test
    fun idleToCompletedHappyPath() {
        val sm = RenderStateMachine()
        sm.start("Project A")
        assertEquals(RenderPhase.PREPARING, sm.current.phase)
        sm.running()
        assertEquals(RenderPhase.RUNNING, sm.current.phase)
        sm.report(42)
        assertEquals(42, sm.current.progress)
        sm.complete("/tmp/a.mp4")
        assertEquals(RenderPhase.COMPLETED, sm.current.phase)
        assertEquals(100, sm.current.progress)
        assertEquals("/tmp/a.mp4", sm.current.outputPath)
        assertTrue(sm.current.isTerminal)
        assertFalse(sm.current.isActive)
    }

    @Test
    fun cancelMidway() {
        val sm = RenderStateMachine()
        sm.start("P")
        sm.running()
        sm.report(30)
        sm.cancel()
        assertEquals(RenderPhase.CANCELLED, sm.current.phase)
        assertFalse(sm.current.canStart == false)
        assertTrue(sm.current.isTerminal)
    }

    @Test
    fun failureDuringPreparation() {
        val sm = RenderStateMachine()
        sm.start("P")
        sm.fail("disk full")
        assertEquals(RenderPhase.FAILED, sm.current.phase)
        assertEquals("disk full", sm.current.error)
    }

    @Test
    fun progressIgnoredOutsideRunning() {
        val sm = RenderStateMachine()
        sm.report(50)
        assertEquals(RenderPhase.IDLE, sm.current.phase)
        assertEquals(0, sm.current.progress)
        sm.start("P")
        sm.report(10)
        assertEquals(0, sm.current.progress) // still PREPARING
    }

    @Test
    fun restartAfterTerminal() {
        val sm = RenderStateMachine()
        sm.start("Old")
        sm.running()
        sm.complete("/tmp/old.mp4")
        sm.start("New")
        assertEquals(RenderPhase.PREPARING, sm.current.phase)
        assertEquals("New", sm.current.projectName)
        assertEquals(0, sm.current.progress)
    }

    @Test
    fun startIsIdempotentWhileActive() {
        val sm = RenderStateMachine()
        sm.start("P")
        sm.running()
        val first = sm.current
        sm.start("Other")
        assertEquals(first, sm.current)
    }

    @Test
    fun progressClamped() {
        val sm = RenderStateMachine()
        sm.start("P")
        sm.running()
        sm.report(120)
        assertEquals(100, sm.current.progress)
        sm.report(-5)
        assertEquals(0, sm.current.progress)
    }
}