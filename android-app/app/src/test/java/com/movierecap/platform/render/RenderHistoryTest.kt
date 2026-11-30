package com.movierecap.platform.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderHistoryTest {

    private fun record(id: String, status: String = "COMPLETED") = RenderRecord(
        id = id,
        projectName = "Project $id",
        status = status,
        startedAtMs = 1_000,
        finishedAtMs = 5_000,
        outputUri = "file:///tmp/$id.mp4",
    )

    @Test
    fun addInsertsNewestFirst() {
        val history = RenderHistory()
        history.add(record("a"))
        history.add(record("b"))
        assertEquals(listOf("b", "a"), history.records.map { it.id })
    }

    @Test
    fun removeAndClear() {
        val history = RenderHistory()
        history.add(record("a"))
        history.add(record("b"))
        assertTrue(history.remove("a"))
        assertEquals(listOf("b"), history.records.map { it.id })
        assertFalse(history.remove("zzz"))
        history.clear()
        assertTrue(history.isEmpty)
    }

    @Test
    fun honorsMaxEntries() {
        val history = RenderHistory(maxEntries = 3)
        repeat(10) { history.add(record("id$it")) }
        assertEquals(3, history.records.size)
        assertEquals("id9", history.records[0].id)
    }

    @Test
    fun serializationRoundTrip() {
        val history = RenderHistory()
        history.add(record("a", "FAILED"))
        val json = RenderHistory.serialize(history.records)
        val decoded = RenderHistory.deserialize(json)
        assertEquals(history.records, decoded)
    }

    @Test
    fun deserializeToleratesGarbage() {
        assertTrue(RenderHistory.deserialize("not json").isEmpty())
    }

    @Test
    fun durationIsComputed() {
        assertEquals(4_000L, record("a").durationMs)
    }
}