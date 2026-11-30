package com.movierecap.platform.render

import kotlinx.serialization.Serializable

/** One finished (or aborted) export, kept in local history on-device. */
@Serializable
data class RenderRecord(
    val id: String,
    val projectName: String,
    val status: String,          // RenderPhase name: COMPLETED | FAILED | CANCELLED
    val startedAtMs: Long,
    val finishedAtMs: Long,
    val outputUri: String? = null,
    val error: String? = null,
) {
    val durationMs: Long get() = (finishedAtMs - startedAtMs).coerceAtLeast(0)
}

/**
 * In-memory render history with JSON (de)serialization. A small disk adapter
 * ([RenderHistoryStore]) wraps this for persistence; the pure core is
 * unit-testable without Android classes.
 */
class RenderHistory(
    initial: List<RenderRecord> = emptyList(),
    private val maxEntries: Int = 50,
) {
    private val _records = initial.toMutableList()

    val records: List<RenderRecord> get() = _records.toList()
    val isEmpty: Boolean get() = _records.isEmpty()

    fun add(record: RenderRecord) {
        _records.add(0, record)
        while (_records.size > maxEntries) _records.removeAt(_records.size - 1)
    }

    fun remove(id: String): Boolean = _records.removeAll { it.id == id }

    fun clear() = _records.clear()

    companion object {
        fun serialize(records: List<RenderRecord>): String =
            kotlinx.serialization.json.Json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(RenderRecord.serializer()),
                records,
            )

        fun deserialize(encoded: String): List<RenderRecord> =
            runCatching {
                kotlinx.serialization.json.Json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(RenderRecord.serializer()),
                    encoded,
                )
            }.getOrDefault(emptyList())
    }
}