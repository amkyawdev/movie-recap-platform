package com.movierecap.platform.editor.livepreview

import com.movierecap.platform.editor.AudioTrack
import com.movierecap.platform.editor.EffectConfig
import com.movierecap.platform.editor.PreviewTimeline
import com.movierecap.platform.editor.Scene
import com.movierecap.platform.editor.SubtitleCue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Kotlin-side canonical preview timeline. The pipeline stages push incremental
 * updates (subtitles after transcription, scenes after analysis, audio after
 * narration, effects after styling) and [PreviewSyncManager] mirrors each
 * bump to the WebGL view, keeping the shareable contract in sync.
 */
class PreviewTimelineRepository {
    private val _timeline = MutableStateFlow(PreviewTimeline())
    val timeline: StateFlow<PreviewTimeline> = _timeline

    data class Update(
        val subtitles: List<SubtitleCue>? = null,
        val scenes: List<Scene>? = null,
        val audio: List<AudioTrack>? = null,
        val effects: List<EffectConfig>? = null,
        val durationMs: Long? = null,
        val status: String? = null,
    )

    fun push(update: Update) {
        val cur = _timeline.value
        _timeline.value = PreviewTimeline(
            durationMs = update.durationMs ?: cur.durationMs,
            subtitles = update.subtitles ?: cur.subtitles,
            scenes = update.scenes ?: cur.scenes,
            audio = update.audio ?: cur.audio,
            effects = update.effects ?: cur.effects,
            status = update.status ?: cur.status,
            version = cur.version + 1,
        )
    }

    /**
     * Serialize the full timeline to the shape timeline.js applyIncrementalUpdate
     * expects. The JS model replaces whole arrays per update, so sending the
     * complete state keeps the two sides trivially in sync.
     */
    fun timelineJson(): String =
        kotlinx.serialization.json.Json.encodeToString(PreviewTimeline.serializer(), _timeline.value)
}