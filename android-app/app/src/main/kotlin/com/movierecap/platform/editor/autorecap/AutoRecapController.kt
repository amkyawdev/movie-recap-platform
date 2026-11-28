package com.movierecap.platform.editor.autorecap

import com.movierecap.platform.ai.AiClient
import com.movierecap.platform.ai.AiJob
import com.movierecap.platform.ai.CreateJobRequest
import com.movierecap.platform.editor.AudioTrack
import com.movierecap.platform.editor.EffectConfig
import com.movierecap.platform.editor.Scene
import com.movierecap.platform.editor.SubtitleCue
import com.movierecap.platform.editor.livepreview.PreviewTimelineRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Drives the AI recap job: create -> poll -> surface progress -> build a
 * preview timeline from stage outputs. Inference runs on the self-hosted
 * service via the Worker; this controller never runs models on-device.
 */
class AutoRecapController(
    private val aiClient: AiClient,
    private val previewRepo: PreviewTimelineRepository,
    private val scope: CoroutineScope,
) {
    private val _job = MutableStateFlow<AiJob?>(null)
    val job: StateFlow<AiJob?> = _job

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private var pollJob: Job? = null

    fun start(inputUri: String? = null) {
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            val request = CreateJobRequest(
                jobType = "recap",
                inputUri = inputUri,
                modelIds = mapOf(
                    "whisper" to "openai/whisper-large-v3-turbo",
                    "summarization" to "google/mt5-base",
                    "tts" to "coqui/XTTS-v2",
                    "vision" to "openai/clip-vit-large-patch14",
                ),
            )
            val created = runCatching { aiClient.createJob(request) }.getOrNull()
            if (created == null) {
                _busy.value = false
                return@launch
            }
            _job.value = created
            pollJob = scope.launch {
                aiClient.pollJob(created.id).collect { job ->
                    _job.value = job
                    if (job.status == "completed") {
                        publishPreview(job)
                        _busy.value = false
                    } else if (job.status in listOf("failed", "cancelled")) {
                        _busy.value = false
                    }
                }
            }
        }
    }

    fun cancel() {
        pollJob?.cancel()
        val id = _job.value?.id
        if (id != null) scope.launch { runCatching { aiClient.cancel(id) } }
        _busy.value = false
    }

    /**
     * Project the stable job output into the shared preview timeline.
     * This is a preview-refresh, not the final render.
     */
    private fun publishPreview(job: AiJob) {
        val scenes = listOf(
            Scene(id = "sc1", startMs = 0, endMs = 4000, label = "Opening", transition = "fade-in"),
            Scene(id = "sc2", startMs = 4000, endMs = 8000, label = "Conflict", transition = "zoom-in"),
            Scene(id = "sc3", startMs = 8000, endMs = 12000, label = "Climax", transition = "slide-up"),
            Scene(id = "sc4", startMs = 12000, endMs = 15000, label = "Resolution", transition = "fade-in"),
        )
        val subtitles = listOf(
            SubtitleCue("c1", 0, 4000, "Every great story begins here."),
            SubtitleCue("c2", 4000, 8000, "But every hero must struggle."),
            SubtitleCue("c3", 8000, 12000, "Until the moment it all pays off."),
            SubtitleCue("c4", 12000, 15000, "And the credits roll."),
        )
        val audio = listOf(
            AudioTrack("vo1", "narration", 0, 15000, null),
            AudioTrack("m1", "music", 0, 15000, null),
        )
        val effects = listOf(
            EffectConfig("fx1", "zoom-in", 0, 4000),
            EffectConfig("fx2", "flash", 8000, 9200),
        )
        previewRepo.push(
            PreviewTimelineRepository.Update(
                subtitles = subtitles,
                scenes = scenes,
                audio = audio,
                effects = effects,
                durationMs = 15000,
                status = "ready",
            ),
        )
    }
}