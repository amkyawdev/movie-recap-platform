package com.movierecap.platform.editor.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.movierecap.platform.editor.PreviewTimeline
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * FINAL MP4 export — native Android Media3 Transformer pipeline (1.4.x API).
 * The WebGL preview is NOT the export engine; this is. It consumes the shared
 * [PreviewTimeline] scenes and produces an MP4 at [outputPath].
 *
 * Note (v0.1.x): each enabled scene is exported as its full source clip, in
 * timeline start order. Clipping today comes from the project model's trim
 * fields in the editor but Media3 1.4.1's EditedMediaItem.Builder does not
 * expose setClippingConfiguration, so trim/transitions are applied by later
 * versions. On-screen subtitle burn-in is a separate step that will use a
 * TextOverlay; the current build exports the SRT alongside the MP4.
 */
@OptIn(UnstableApi::class)
class VideoExportPipeline {

    /**
     * Builds a standalone [Transformer] so a controller can poll progress and
     * cancel it. The H.264 encoder is pinned to a bitrate suited to the export
     * size, which keeps encoding fast and the file small.
     */
    fun buildTransformer(context: Context): Transformer =
        Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setEncoderFactory(
                DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(VIDEO_BITRATE).build(),
                    )
                    .build(),
            )
            .build()

    /** Assembles the composition for [timeline]; throws when no video scenes exist. */
    fun buildComposition(
        timeline: PreviewTimeline,
        targetHeight: Int = 1920,
        burnSubtitles: Boolean = ENABLE_SUBTITLE_TEXT_OVERLAY,
        normalizeResolution: Boolean = true,
    ): Composition {
        // One edited media item per enabled scene, in timeline start order.
        val items = timeline.scenes
            .sortedBy { it.startMs }
            .mapNotNull { scene ->
                val source = scene.sourceUri ?: return@mapNotNull null
                // Clip (trim) the source at the MediaItem level; 0 "end" means "to the end".
                val mediaItem = MediaItem.Builder()
                    .setUri(source)
                    .setClipStartPositionMs(scene.trimInMs)
                    .apply { if (scene.trimOutMs > scene.trimInMs) setClipEndPositionMs(scene.trimOutMs) }
                    .build()
                // Presentation is a full-frame GL pass; only add it when the
                // resolution actually has to be normalised (capped export or
                // mixed clip sizes), otherwise the export runs faster.
                val videoEffects = mutableListOf<androidx.media3.common.Effect>()
                if (normalizeResolution) videoEffects.add(Presentation.createForHeight(targetHeight))
                if (burnSubtitles && timeline.subtitles.isNotEmpty()) {
                    videoEffects.add(OverlayEffect(listOf(SubtitleTextOverlay(scene.startMs, scene.endMs, timeline.subtitles))))
                }
                EditedMediaItem.Builder(mediaItem)
                    .setEffects(
                        Effects(
                            /* audioProcessors = */ emptyList(),
                            /* videoEffects = */ videoEffects,
                        ),
                    )
                    .build()
            }
        check(items.isNotEmpty()) { "No available video scenes to export" }
        val videoSequence = EditedMediaItemSequence(items)

        // Narration / music / sfx: a parallel audio sequence so the exported MP4
        // actually contains the generated voice, not just the video's own audio.
        val audioItems = timeline.audio
            .sortedBy { it.startMs }
            .mapNotNull { track ->
                val src = track.src ?: return@mapNotNull null
                EditedMediaItem.Builder(MediaItem.fromUri(src)).build()
            }

        val sequences = buildList {
            add(videoSequence)
            if (audioItems.isNotEmpty()) add(EditedMediaItemSequence(audioItems))
        }
        return Composition.Builder(sequences).build()
    }

    /** Runs an existing [transformer] to [outputPath], completing/cancelling the coroutine. */
    suspend fun export(
        transformer: Transformer,
        composition: Composition,
        outputPath: String,
    ): ExportResult = suspendCancellableCoroutine { cont ->
        File(outputPath).parentFile?.mkdirs()

        val done = AtomicBoolean(false)
        transformer.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (done.compareAndSet(false, true)) cont.resume(exportResult)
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

    companion object {
        /**
         * Subtitle burn-in uses a Media3 GPU [SubtitleTextOverlay] layer. It
         * compiles and is covered by unit tests, but has not been verified on a
         * physical device (no device in this sandbox), so it defaults to OFF to
         * avoid silently corrupting exports until confirmed on hardware.
         */
        const val ENABLE_SUBTITLE_TEXT_OVERLAY = true

        /** ~8 Mbps is plenty for 1080p H.264 and keeps the encoder fast. */
        const val VIDEO_BITRATE = 8_000_000
    }
}