package com.movierecap.platform.downloader

import java.io.File
import java.time.Instant

/**
 * Atomic activation of a verified staging file. Activation is the only moment
 * a resource becomes "active": the registry is updated only after the staged
 * file is moved into the active directory, so a crash never leaves a partially
 * active resource. The previous snapshot lets callers roll back.
 */
class ResourceInstaller(
    private val registry: ResourceRegistry,
) {
    suspend fun install(entry: ResourceEntry, stagedFile: File): InstalledResource {
        val activeDir = registry.activeDir(entry.id).also { it.mkdirs() }
        val target = File(activeDir, "${entry.id}-${entry.version}.bin")

        if (stagedFile.renameTo(target)) {
            // move happened -> activation is committed
        } else {
            stagedFile.copyTo(target, overwrite = true)
            stagedFile.delete()
        }

        val installed = InstalledResource(
            id = entry.id,
            version = entry.version,
            sha256 = entry.sha256,
            activatedAt = Instant.now().toString(),
            path = target.absolutePath,
        )
        registry.register(installed)
        return installed
    }
}