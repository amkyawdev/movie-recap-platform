package com.movierecap.platform.editor.project

import android.content.Context
import java.io.File

/**
 * On-disk store for local editing projects. Each project is one JSON file
 * under `filesDir/projects/{id}.mp` — the same serialization as
 * [EditSession], so projects are portable and free of backend involvement.
 */
class ProjectRepository(context: Context, private val json: kotlinx.serialization.json.Json = EditSession.json()) {

    private val dir: File = File(context.filesDir, "projects").apply { mkdirs() }

    fun save(project: MediaProject) {
        dir.mkdirs()
        val target = File(dir, sanitize(project.id) + ".mp")
        target.writeText(json.encodeToString(MediaProject.serializer(), project))
    }

    fun load(id: String): MediaProject? {
        val f = File(dir, sanitize(id) + ".mp")
        if (!f.exists()) return null
        return runCatching {
            json.decodeFromString(MediaProject.serializer(), f.readText())
        }.getOrNull()
    }

    fun list(): List<MediaProject> =
        dir.listFiles { it.extension == "mp" }
            .orEmpty()
            .mapNotNull { f ->
                runCatching {
                    json.decodeFromString(MediaProject.serializer(), f.readText())
                }.getOrNull()
            }
            .sortedByDescending { it.updatedAtMs }

    fun delete(id: String) {
        File(dir, sanitize(id) + ".mp").delete()
    }

    private fun sanitize(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
}