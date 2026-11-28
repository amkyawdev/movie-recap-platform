package com.movierecap.platform.editor.engine

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.Transformer.ProgressListener
import com.movierecap.platform.editor.PreviewTimeline
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * FINAL MP4 export — native Android Media3 Transformer pipeline.
 * The WebGL preview is NOT the export engine; this is. It consumes the shared
 * [PreviewTimeline] (scenes + audio + effects) and produces an MP4 into
 * filesDir/exports/.
 */
@UnstableApi
class VideoExportPipeline {

    suspend fun export(
        context: Context,
        timeline: PreviewTimeline,
        outputUri: Uri,
        progressListener: (Int) -> Unit = {},
    ): ExportResult = suspendCancellableCoroutine { cont ->
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .build()

        // One edited media item per scene; audio/video are concatenated in order.
        val items = timeline.scenes.map { scene ->
            val mediaItem = MediaItem.fromUri(scene.sourceUri ?: Uri.EMPTY)
            EditedMediaItem.Builder(mediaItem)
                .setStartPositionMs(scene.startMs)
                .setEndPositionMs(scene.endMs)
                .setEffects(
                    Effects(
                        listOf(Presentation.createForHeight(1920)),
                        emptyList(),
                    ),
                )
                .build()
        }
        if (items.isEmpty()) {
            cont.resumeWithException(IllegalStateException("No scenes to export"))
            return@suspendCancellableCoroutine
        }
        val composition = Composition.Builder(items).build()

        val done = AtomicBoolean(false)
        transformer.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (done.compareAndSet(false, true)) cont.resume(exportResult)
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exception: Exception) {
                if (done.compareAndSet(false, true)) cont.resumeWithException(exception)
            }
        })
        transformer.addProgressListener(object : ProgressListener {
            override fun onProgressChanged(progressState: Transformer.ProgressState) {
                val percent = when (progressState) {
                    is Transformer.ProgressState.PROGRESS_STATE_AVAILABLE -> progressState.progress
                    else -> 0
                }
                progressListener(percent)
            }
        })

        cont.invokeOnCancellation {
            transformer.cancel()
            done.set(true)
        }
        transformer.start(composition, outputUri)
    }
}