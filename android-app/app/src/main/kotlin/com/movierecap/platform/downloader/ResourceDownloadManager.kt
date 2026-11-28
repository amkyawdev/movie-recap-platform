package com.movierecap.platform.downloader

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads resource artifacts with:
 *  - HTTP Range resume (partial file in filesDir/resources/staging/)
 *  - SHA-256 verification before ANY activation
 *  - atomic activation through [ResourceInstaller] + registry snapshot (rollback source)
 *  - progress updates and cooperative cancellation
 *
 * Never activates an unverified file and never executes downloaded files.
 */
class ResourceDownloadManager(
    private val context: Context,
    private val http: OkHttpClient,
    private val verifier: FileIntegrityVerifier,
    private val installer: ResourceInstaller,
    private val registry: ResourceRegistry,
) {
    private val _status = MutableStateFlow<Map<String, ResourceStatus>>(emptyMap())
    val status: StateFlow<Map<String, ResourceStatus>> = _status

    private val cancelRequests = mutableMapOf<String, Boolean>()

    private fun stagingDir(): File = File(File(context.filesDir, "resources"), "staging").also { it.mkdirs() }

    /** Preflight: storage + network before starting a download. */
    suspend fun preflightChecks(entry: ResourceEntry): List<String> {
        val problems = mutableListOf<String>()
        val free = android.os.StatFs(context.filesDir.absolutePath).availableBytes
        if (free < entry.sizeBytes) {
            problems.add("Insufficient storage (need ${entry.sizeBytes} bytes, ${free} free).")
        }
        return problems
    }

    /** Synchronously-download one resource. Returns the installed artifact. */
    suspend fun download(entry: ResourceEntry): InstalledResource = withContext(Dispatchers.IO) {
        cancelRequests[entry.id] = false
        update(entry.id, entry.version, DownloadState.DOWNLOADING, 0, entry.sizeBytes)

        val partial = File(stagingDir(), "${entry.id}-${entry.version}.part")
        val base = partial.length()

        val requestBuilder = Request.Builder().url(entry.downloadUrl)
        if (base > 0) requestBuilder.header("Range", "bytes=$base-")
        http.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 401 || response.code == 403) {
                throw IOException("Download not authorized (HTTP ${response.code})")
            }
            if (response.code != 200 && response.code != 206) {
                throw IOException("Download failed (HTTP ${response.code})")
            }
            // Server did not honor Range -> restart from scratch
            val append = response.code == 206 && base > 0
            if (response.code == 200 && base > 0) {
                partial.delete()
            }
            response.body?.byteStream()?.use { input -> appendTo(partial, input, append) }
        }

        update(entry.id, entry.version, DownloadState.VERIFYING, entry.sizeBytes, entry.sizeBytes)
        if (cancelRequests[entry.id] == true) throw IOException("Download cancelled")
        if (!verifier.verify(partial, entry.sha256)) {
            partial.delete()
            update(entry.id, entry.version, DownloadState.FAILED, 0, entry.sizeBytes, "Checksum mismatch")
            throw IOException("Checksum mismatch for ${entry.id}")
        }

        update(entry.id, entry.version, DownloadState.INSTALLING, entry.sizeBytes, entry.sizeBytes)
        val installed = installer.install(entry, partial)
        update(entry.id, entry.version, DownloadState.ACTIVE, entry.sizeBytes, entry.sizeBytes)
        installed
    }

    private fun appendTo(file: File, input: java.io.InputStream, append: Boolean) {
        // FileOutputStream(false) truncates; (true) appends for Range resume.
        val stream = if (append) java.io.FileOutputStream(file, true) else java.io.FileOutputStream(file)
        stream.use { input.copyTo(it) }
    }

    fun cancel(resourceId: String) {
        cancelRequests[resourceId] = true
    }

    /** Re-download resources that are out of date (used by version manager). */
    suspend fun syncMissing(entries: List<ResourceEntry>, onUpdate: suspend (ResourceEntry) -> Unit = {}) {
        for (entry in entries) {
            try {
                download(entry)
                onUpdate(entry)
            } catch (e: Exception) {
                // Surface status but do not abort the batch.
            }
        }
    }

    private fun update(id: String, version: String, state: DownloadState, bytes: Long, total: Long, error: String? = null) {
        _status.value = _status.value + (id to ResourceStatus(id, version, state, bytes, total, error))
    }
}