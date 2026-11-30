package com.movierecap.platform.render

import android.content.Context
import java.io.File

/**
 * Disk adapter for [RenderHistory]: the local render history survives app
 * restarts as one JSON file. Pure (de)serialization lives in [RenderHistory];
 * this class only bridges to the filesystem.
 */
class RenderHistoryStore(context: Context) {

    private val file = File(context.filesDir, "render_history.json")

    fun load(): RenderHistory {
        val loaded = runCatching { RenderHistory.deserialize(file.readText()) }.getOrDefault(emptyList())
        return RenderHistory(loaded)
    }

    fun save(history: RenderHistory) {
        runCatching { file.writeText(RenderHistory.serialize(history.records)) }
    }

    fun clear() {
        file.delete()
    }
}