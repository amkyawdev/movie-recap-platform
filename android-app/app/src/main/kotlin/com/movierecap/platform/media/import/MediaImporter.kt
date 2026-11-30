package com.movierecap.platform.media.import

import android.content.Context
import android.net.Uri
import com.movierecap.platform.editor.project.ProjectClip
import java.util.UUID

/**
 * Storage Access Framework helpers for importing media. The actual documents
 * are picked by the UI (via `ActivityResultContracts.OpenMultipleDocuments`);
 * this object persists the read permissions (so the URIs stay usable across
 * process restarts) and derives a [ProjectClip] with a MIME-based kind.
 */
object MediaImporter {

    /** Keeps the SAF grant alive; must be called while the activity is resumed. */
    fun persistReadPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun kindFor(mime: String?): String = when {
        mime?.startsWith("video/") == true -> "video"
        mime?.startsWith("image/") == true -> "image"
        mime?.startsWith("audio/") == true -> "audio"
        else -> "video"
    }

    fun toClip(uri: Uri, displayName: String?, mime: String?): ProjectClip = ProjectClip(
        id = UUID.randomUUID().toString(),
        name = displayName ?: uri.lastPathSegment ?: "Clip",
        kind = kindFor(mime),
        uri = uri.toString(),
        startMs = 0,
        volume = 1f,
        opacity = 1f,
        scale = 1f,
    )
}