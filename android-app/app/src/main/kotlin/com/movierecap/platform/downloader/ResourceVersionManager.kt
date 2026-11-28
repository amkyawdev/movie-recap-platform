package com.movierecap.platform.downloader

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Tracks the newest manifest vs the installed active version per resource.
 * A resource is "out of date" when the manifest version differs from the
 * active version in the registry.
 */
class ResourceVersionManager(private val registry: ResourceRegistry) {
    private val _versions = MutableStateFlow<Map<String, String>>(emptyMap())
    val versions: StateFlow<Map<String, String>> = _versions

    suspend fun applyManifest(manifest: ResourceManifest) {
        _versions.value = manifest.packs
            .flatMap { it.resources.map { r -> r.id to r.version } }
            .toMap()
    }

    suspend fun needsUpdate(resourceId: String, manifestVersion: String): Boolean {
        val active = registry.activeVersion(resourceId)
        return active != manifestVersion
    }

    fun versionFor(resourceId: String): String? = _versions.value[resourceId]
}