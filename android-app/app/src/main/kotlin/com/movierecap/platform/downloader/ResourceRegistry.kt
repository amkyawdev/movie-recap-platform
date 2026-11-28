package com.movierecap.platform.downloader

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * File-based registry of installed/active resource versions. Persists an
 * immutable snapshot under filesDir/resources/registry.json so activation is
 * atomic (write-temp + rename) and can be rolled back by swapping a snapshot.
 */
@Serializable
data class InstalledResource(
    val id: String,
    val version: String,
    val sha256: String,
    val activatedAt: String,
    val path: String,
)

@Serializable
data class RegistrySnapshot(
    val resources: List<InstalledResource> = emptyList(),
)

class ResourceRegistry(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val registryDir: File get() = File(context.filesDir, "resources")
    private val registryFile: File get() = File(registryDir, "registry.json")

    /** Files are stored under filesDir/resources/active/<id>/ for activation. */
    fun activeDir(resourceId: String): File = File(File(registryDir, "active"), resourceId)

    suspend fun load(): RegistrySnapshot = withContext(Dispatchers.IO) {
        if (!registryFile.exists()) return@withContext RegistrySnapshot()
        runCatching {
            json.decodeFromString<RegistrySnapshot>(registryFile.readText())
        }.getOrDefault(RegistrySnapshot())
    }

    suspend fun installed(resourceId: String): InstalledResource? = load().resources.firstOrNull { it.id == resourceId }

    suspend fun activeVersion(resourceId: String): String? = installed(resourceId)?.version

    suspend fun write(snapshot: RegistrySnapshot) {
        withContext(Dispatchers.IO) {
            registryDir.mkdirs()
            val tmp = File(registryDir, "registry.json.tmp")
            tmp.writeText(json.encodeToString(RegistrySnapshot.serializer(), snapshot))
            if (!tmp.renameTo(registryFile)) {
                // Fallback for edge cases where rename across filesystems fails
                registryFile.delete()
                tmp.renameTo(registryFile)
            }
        }
    }

    suspend fun register(resource: InstalledResource) {
        val snapshot = load()
        val updated = snapshot.resources.filterNot { it.id == resource.id } + resource
        write(RegistrySnapshot(updated))
    }

    suspend fun unregister(resourceId: String) {
        val snapshot = load()
        write(RegistrySnapshot(snapshot.resources.filterNot { it.id == resourceId }))
    }

    /** Rollback helper: restore the registry to a previous snapshot. */
    suspend fun restore(snapshot: RegistrySnapshot) = write(snapshot)
}