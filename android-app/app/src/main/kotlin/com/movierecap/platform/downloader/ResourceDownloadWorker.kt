package com.movierecap.platform.downloader

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.movierecap.platform.MovieRecapApp
import kotlinx.coroutines.CancellationException

/**
 * WorkManager worker for one resource download. Runs in the background with
 * network + battery constraints; failures are retried with backoff up to a
 * bounded number of attempts. Progress is surfaced via setProgress and the
 * in-memory [ResourceDownloadManager.status] flow.
 */
class ResourceDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val input = inputData
        val id = input.getString(KEY_ID) ?: return Result.failure()
        val version = input.getString(KEY_VERSION) ?: return Result.failure()
        val url = input.getString(KEY_URL) ?: return Result.failure()
        val sha256 = input.getString(KEY_SHA256) ?: return Result.failure()
        val size = input.getLong(KEY_SIZE, 0L)

        val container = (applicationContext as MovieRecapApp).container
        val entry = ResourceEntry(
            id = id,
            version = version,
            sizeBytes = size,
            sha256 = sha256,
            downloadUrl = url,
        )

        return try {
            val installed = container.resourceDownloadManager.download(entry)
            setProgress(progressData(id, "ACTIVE", installed))
            Result.success(workDataOf(KEY_ID to id, KEY_VERSION to version, "installed" to true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setProgress(progressData(id, "FAILED", null, e.message))
            if (runAttemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                Result.failure(workDataOf(KEY_ID to id, "error" to (e.message ?: "download failed")))
            }
        }
    }

    private fun progressData(id: String, state: String, installed: InstalledResource?, error: String? = null): Data {
        return workDataOf(
            KEY_ID to id,
            "state" to state,
            "version" to (installed?.version ?: ""),
            "error" to (error ?: ""),
        )
    }

    companion object {
        const val KEY_ID = "resource_id"
        const val KEY_VERSION = "version"
        const val KEY_URL = "url"
        const val KEY_SHA256 = "sha256"
        const val KEY_SIZE = "size"
        private const val MAX_ATTEMPTS = 3
    }
}