package com.movierecap.platform.media.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Publishes a rendered MP4 into the phone's shared storage so it shows up in
 * the Gallery / Files app (Movies/MovieRenderStudio). API 29+ uses MediaStore
 * (no permission needed); older versions copy to the app's external Movies dir.
 */
object MediaStoreSaver {

    /**
     * Publishes the render. Tries the shared MediaStore first (Gallery), then
     * the app's external Movies folder (visible in Files → Android/data/...),
     * and finally the app-private file — so a completed render is never lost
     * because one storage route is unavailable on a given OEM build.
     */
    fun saveVideo(context: Context, file: File, displayName: String): Uri? {
        if (!file.exists() || file.length() == 0L) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, file, displayName)?.let { return it }
        }
        saveToExternalMovies(context, file, displayName)?.let { return it }
        return runCatching { Uri.fromFile(file) }.getOrNull()
    }

    private fun saveViaMediaStore(context: Context, file: File, displayName: String): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MovieRenderStudio")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        return runCatching {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("no output stream")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        }.getOrElse {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    private fun saveToExternalMovies(context: Context, file: File, displayName: String): Uri? {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "MovieRenderStudio").apply { mkdirs() }
        val dest = File(dir, displayName)
        return runCatching { file.copyTo(dest, overwrite = true); Uri.fromFile(dest) }.getOrNull()
    }
}