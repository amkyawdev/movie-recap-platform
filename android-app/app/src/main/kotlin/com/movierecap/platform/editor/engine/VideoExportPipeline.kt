package com.movierecap.platform.editor.engine

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.movierecap.platform.editor.PreviewTimeline
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * FINAL MP4 export — native Android Media3 Transformer pipeline (1.4.x API).
 * The WebGL preview is NOT the export engine; this is. It consumes the shared
 * [PreviewTimeline] scenes and produces an MP4 at [outputPath] (a filesystem
 * path, passed as a String per the media3 Transformer.start contract).
 */
@OptIn(UnstableApi::class)
class VideoExportPipeline {

    suspend fun export(
        context: Context,
        timeline: PreviewTimeline,
        outputPath: String,
        progressListener: (Int) -> Unit = {},
    ): ExportResult = suspendCancellableCoroutine { cont ->
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .build()

        // One edited media item per selected scene (full source clip).
        val items = timeline.scenes.mapNotNull { scene ->
            val source = scene.sourceUri ?: return@mapNotNull null
            EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.parse(source)))
                .setEffects(
                    Effects(
                        /* audioProcessors = */ emptyList(),
                        /* videoEffects = */ listOf(Presentation.createForHeight(1920)),
                    ),
                )
                .build()
        }
        if (items.isEmpty()) {
            cont.resumeWithException(IllegalStateException("No available scenes to export"))
            return@suspendCancellableCoroutine
        }
        val sequence = EditedMediaItemSequence(items)
        val composition = Composition.Builder(sequence).build()

        val done = AtomicBoolean(false)
        progressListener(0)
        transformer.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (done.compareAndSet(false, true)) {
                    progressListener(100)
                    cont.resume(exportResult)
                }
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exception: ExportException) {
                if (done.compareAndSet(false, true)) cont.resumeWithException(exception)
            }
        })

        cont.invokeOnCancellation {
            transformer.cancel()
            done.set(true)
        }
        transformer.start(composition, outputPath)
    }
}