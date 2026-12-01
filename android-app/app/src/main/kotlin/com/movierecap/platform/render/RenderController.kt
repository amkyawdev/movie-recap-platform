package com.movierecap.platform.render

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.movierecap.platform.editor.AudioTrack
import com.movierecap.platform.editor.PreviewTimeline
import com.movierecap.platform.editor.Scene
import com.movierecap.platform.editor.SubtitleCue
import com.movierecap.platform.editor.engine.VideoExportPipeline
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.media.export.MediaStoreSaver
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drives a native Media3 export for a [MediaProject] and keeps the
 * [RenderStateMachine] and local [RenderHistory] in sync.
 *
 * Progress is polled from the Transformer (real), not guessed: 1.4.1 has no
 * completion callback, so a loop calls `transformer.getProgress`. Cancellation
 * cancels the job, which cancels the transformer via the suspend pipeline.
 */
@OptIn(UnstableApi::class)
class RenderController(
    private val context: Context,
    private val pipeline: VideoExportPipeline,
    private val historyStore: RenderHistoryStore,
    private val scope: CoroutineScope,
) {
    val stateMachine = RenderStateMachine()
    val history: RenderHistory = historyStore.load()

    private var activeJob: Job? = null

    val isRendering: Boolean get() = stateMachine.current.isActive

    private companion object {
        val AUDIO_KINDS = setOf("audio", "voice", "sfx")
    }

    fun projectToTimeline(project: MediaProject): PreviewTimeline {
        val scenes = project.clips
            .filter { it.enabled && it.kind == "video" }
            .map { c ->
                Scene(
                    id = c.id,
                    startMs = c.startMs,
                    endMs = c.startMs + c.trimmedEndMs,
                    label = c.name,
                    sourceUri = c.uri,
                    transition = "fade-in",
                    trimInMs = c.trimInMs,
                    trimOutMs = c.trimOutMs,
                )
            }
        val audio = project.clips
            .filter { it.enabled && it.kind in AUDIO_KINDS }
            .map { c ->
                AudioTrack(
                    id = c.id,
                    kind = kindForTrack(c.kind),
                    startMs = c.startMs,
                    endMs = c.startMs + c.trimmedEndMs,
                    src = c.uri,
                )
            }
        return PreviewTimeline(
            durationMs = project.durationMs,
            subtitles = project.subtitles.map { SubtitleCue(id = it.index.toString(), startMs = it.startMs, endMs = it.endMs, text = it.text) },
            scenes = scenes,
            audio = audio,
            effects = emptyList(),
            status = "idle",
        )
    }

    private fun kindForTrack(kind: String): String = when (kind) {
        "voice" -> "narration"
        "sfx" -> "sfx"
        else -> "music"
    }

    fun render(project: MediaProject, outputPath: String): Job {
        if (isRendering) return activeJob ?: Job().also { it.cancel() }
        activeJob = scope.launch {
            val timeline = projectToTimeline(project)
            stateMachine.start(project.name)
            val started = System.currentTimeMillis()
            try {
                if (timeline.scenes.none { it.sourceUri != null }) {
                    throw IllegalStateException("This project has no video clips to render.")
                }
                val transformer = pipeline.buildTransformer(context)
                val targetHeight = safeTargetHeight(project)
                val needsNormalize = project.height > targetHeight
                val composition = pipeline.buildComposition(
                    timeline,
                    targetHeight,
                    normalizeResolution = needsNormalize,
                )
                stateMachine.running()

                val holder = ProgressHolder()
                val poller = launch {
                    while (isActive && stateMachine.current.phase == RenderPhase.RUNNING) {
                        runCatching { transformer.getProgress(holder) }.getOrDefault(Transformer.PROGRESS_STATE_UNAVAILABLE)
                            .let { if (it == Transformer.PROGRESS_STATE_AVAILABLE) stateMachine.report(holder.progress) }
                        delay(250)
                    }
                }

                try {
                    pipeline.export(transformer, composition, outputPath)
                } catch (first: Exception) {
                    // Progressive fallbacks so an export always lands:
                    //   1. normalise the resolution (mixed clip sizes),
                    //   2. drop the GPU subtitle burn-in (device without the
                    //      overlay), which still exports video + voice.
                    poller.cancel()
                    val attempts = buildList {
                        if (!needsNormalize) {
                            add(Triple(true, true, "normalise"))
                        }
                        if (timeline.subtitles.isNotEmpty()) {
                            add(Triple(false, true, "no-subtitles"))
                        }
                    }
                    if (attempts.isEmpty()) throw first
                    var last: Exception = first
                    var exported = false
                    for ((burn, normalize, _) in attempts) {
                        val retry = runCatching {
                            pipeline.export(
                                pipeline.buildTransformer(context),
                                pipeline.buildComposition(
                                    timeline,
                                    targetHeight,
                                    burnSubtitles = burn,
                                    normalizeResolution = normalize,
                                ),
                                outputPath,
                            )
                        }
                        if (retry.isSuccess) {
                            exported = true
                            break
                        }
                        last = retry.exceptionOrNull() as? Exception ?: last
                    }
                    if (!exported) throw last
                }
                poller.cancel()
                stateMachine.complete(outputPath)
                // Publish into the phone's Movies/MovieRenderStudio (Gallery) so
                // the rendered MP4 is visible in storage, not just app-private.
                // A publishing failure must NOT mark a successful render failed.
                val saved = runCatching {
                    MediaStoreSaver.saveVideo(
                        context,
                        File(outputPath),
                        "MovieRender_${System.currentTimeMillis()}.mp4",
                    )
                }.getOrNull()
                val location = saved?.toString() ?: Uri.fromFile(File(outputPath)).toString()
                addRecord(project, "COMPLETED", started, outputUri = location)
            } catch (ce: CancellationException) {
                stateMachine.cancel()
                addRecord(project, "CANCELLED", started)
                throw ce
            } catch (e: Exception) {
                stateMachine.fail(e.message ?: "Render failed")
                addRecord(project, "FAILED", started, error = e.message)
            }
        }
        return activeJob!!
    }

    /** Keeps the export resolution sane: longest side at most 1920 px. */
    private fun safeTargetHeight(project: MediaProject): Int {
        val landscape = project.width >= project.height
        val cap = if (landscape) 1080 else 1920
        return project.height.coerceIn(240, cap)
    }

    fun cancel() {
        activeJob?.cancel()
    }

    fun removeRecord(id: String) {
        history.remove(id)
        historyStore.save(history)
    }

    private fun addRecord(project: MediaProject, status: String, started: Long, outputUri: String? = null, error: String? = null) {
        val finished = System.currentTimeMillis()
        history.add(
            RenderRecord(
                id = UUID.randomUUID().toString(),
                projectName = project.name,
                status = status,
                startedAtMs = started,
                finishedAtMs = finished,
                outputUri = outputUri,
                error = error,
            ),
        )
        historyStore.save(history)
    }
}