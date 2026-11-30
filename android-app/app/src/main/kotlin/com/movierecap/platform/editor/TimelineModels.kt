package com.movierecap.platform.editor

import kotlinx.serialization.Serializable

/**
 * Shared timeline/effect configuration contract between the WebGL live preview
 * and the native Media3 export.
 *
 * Visual-parity note (see docs/WEBGL_PREVIEW.md): preview is an approximation
 * — WebGL renders simplified cards/motion; the final MP4 renderer applies the
 * same parameter NAMES and ranges but uses full-res frames and real
 * transitions. Both sides consume a [PreviewTimeline] so drift is reviewable.
 */
@Serializable
data class SubtitleCue(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

@Serializable
data class Scene(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val label: String? = null,
    val sourceUri: String? = null,
    val transition: String? = "fade-in",
    val trimInMs: Long = 0,
    val trimOutMs: Long = 0,
)

@Serializable
data class AudioTrack(
    val id: String,
    val kind: String, // narration | music | sfx
    val startMs: Long,
    val endMs: Long,
    val src: String? = null,
)

@Serializable
data class EffectConfig(
    val id: String,
    val type: String, // fade-in | zoom-in | slide-up | flash
    val startMs: Long,
    val endMs: Long,
    val params: Map<String, Float> = emptyMap(),
)

@Serializable
data class PreviewTimeline(
    val durationMs: Long = 0,
    val subtitles: List<SubtitleCue> = emptyList(),
    val scenes: List<Scene> = emptyList(),
    val audio: List<AudioTrack> = emptyList(),
    val effects: List<EffectConfig> = emptyList(),
    val status: String = "idle",
    val version: Int = 0,
)