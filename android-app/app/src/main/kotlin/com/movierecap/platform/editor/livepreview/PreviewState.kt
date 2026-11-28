package com.movierecap.platform.editor.livepreview

import com.movierecap.platform.editor.PreviewTimeline

/** Immutable UI state for the WebGL live preview. */
data class PreviewUiState(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val status: String = "idle",
    val timelineVersion: Int = 0,
    val timeline: PreviewTimeline = PreviewTimeline(),
) {
    val isReady: Boolean get() = timelineVersion >= 0 && status != "idle"
}