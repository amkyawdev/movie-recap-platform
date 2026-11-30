package com.movierecap.platform.downloader

import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.StateFlow

/**
 * Facade for post-install resource downloads. Coordinates manifest refresh,
 * essential/optional/AI resource downloads, storage checks, version sync,
 * cancellation and cleanup. Used by the UI and by [ResourceDownloadWorker].
 */
class ResourceManager(
    private val context: android.content.Context,
    private val manifestClient: ResourceManifestClient,
    val downloadManager: ResourceDownloadManager,
    private val versionManager: ResourceVersionManager,
    private val registry: ResourceRegistry,
    private val cleanup: ResourceCleanupManager,
    private val workManager: WorkManager,
) {
    val status: StateFlow<Map<String, ResourceStatus>> get() = downloadManager.status

    suspend fun refreshManifest(): ResourceManifest {
        val manifest = manifestClient.fetchManifest()
        versionManager.applyManifest(manifest)
        return manifest
    }

    /**
     * True when a resource entry can be downloaded to the device.
     *
     * `model` resources are deliberately NOT downloadable: AI (including TTS)
     * runs through the backend / HuggingFace Inference API, never by pulling a
     * model artifact onto the device. The UI relies on this to avoid offering
     * an impossible download.
     */
    fun canDownload(entry: ResourceEntry): Boolean = entry.kind != "model"

    /** Download all non-optional resources across essential/optional packs. */
    suspend fun downloadPublicResources(manifest: ResourceManifest): Int {
        val targets = manifest.packs
            .filter { it.category != "ai" }
            .flatMap { it.resources }
            .filter { !it.optional && canDownload(it) }
        var done = 0
        for (entry in targets) {
            if (versionManager.needsUpdate(entry.id, entry.version)) {
                downloadManager.download(entry)
                done++
            }
        }
        return done
    }

    /** Enqueue a single resource via WorkManager (used by BootstrapManager). */
    fun enqueue(entry: ResourceEntry) {
        if (!canDownload(entry)) {
            throw IllegalArgumentException("Model resources are not downloadable on-device: ${entry.id}")
        }
        val request = OneTimeWorkRequestBuilder<ResourceDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setInputData(
                androidx.work.workDataOf(
                    ResourceDownloadWorker.KEY_ID to entry.id,
                    ResourceDownloadWorker.KEY_VERSION to entry.version,
                    ResourceDownloadWorker.KEY_URL to entry.downloadUrl,
                    ResourceDownloadWorker.KEY_SHA256 to entry.sha256,
                    ResourceDownloadWorker.KEY_SIZE to entry.sizeBytes,
                ),
            )
            .build()
        workManager.enqueueUniqueWork(
            "resource:${entry.id}",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel(resourceId: String) = downloadManager.cancel(resourceId)

    suspend fun cleanupStaging() = cleanup.cleanup()

    /** Convenience for the resource screen. */
    suspend fun manifestStatus(): Pair<ResourceManifest, List<ResourceStatus>> {
        val manifest = refreshManifest()
        return manifest to status.value.values.toList()
    }
}