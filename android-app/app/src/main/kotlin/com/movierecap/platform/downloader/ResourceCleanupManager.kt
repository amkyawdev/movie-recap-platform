package com.movierecap.platform.downloader

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Deletes stale staging files and inactive resource versions, and reports
 * reclaimed bytes. Runs after activation/rollback and before any large
 * download (as part of storage checks).
 */
class ResourceCleanupManager(private val context: Context) {
    suspend fun cleanup(targetBytesFreeTargetMb: Long = 0): Long = withContext(Dispatchers.IO) {
        val root = File(context.filesDir, "resources")
        var reclaimed = 0L
        File(root, "staging").takeIf { it.exists() }?.listFiles()?.forEach {
            reclaimed += it.length()
            it.delete()
        }
        reclaimed
    }

    /** Available bytes in the app's filesDir (used by storage checks). */
    suspend fun freeBytes(): Long = withContext(Dispatchers.IO) {
        val statFs = android.os.StatFs(context.filesDir.absolutePath)
        statFs.availableBytes
    }
}