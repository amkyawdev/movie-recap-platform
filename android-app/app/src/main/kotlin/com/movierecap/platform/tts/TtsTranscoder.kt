package com.movierecap.platform.tts

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Compresses a generated take to M4A/AAC with Media3 Transformer.
 *
 * Media3 has no MP3 writer (Android has no MP3 encoder at all), so AAC in an
 * MP4 container is the fast, dependency-free compressed format: it is encoded
 * by the platform hardware encoder and every phone/PC can play it.
 */
@OptIn(UnstableApi::class)
object TtsTranscoder {

    suspend fun toM4a(context: Context, source: File): File = withContext(Dispatchers.IO) {
        val out = File(source.parentFile, source.nameWithoutExtension + ".m4a")
        if (out.exists()) out.delete()
        val transformer = Transformer.Builder(context)
            .setAudioMimeType(androidx.media3.common.MimeTypes.AUDIO_AAC)
            .build()
        val item = EditedMediaItem.Builder(MediaItem.fromUri(source.toURI().toString())).build()
        val composition = Composition.Builder(EditedMediaItemSequence(item)).build()
        suspendCancellableCoroutine { cont ->
            transformer.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    cont.resume(out)
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exception: ExportException) {
                    cont.resumeWithException(exception)
                }
            })
            cont.invokeOnCancellation { transformer.cancel() }
            transformer.start(composition, out.absolutePath)
        }
        out
    }
}
