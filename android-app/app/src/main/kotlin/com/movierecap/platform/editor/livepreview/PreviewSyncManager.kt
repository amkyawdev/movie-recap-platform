package com.movierecap.platform.editor.livepreview

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject

/**
 * Keeps the Kotlin preview state and the WebGL timeline synchronized:
 *  - every repo update is reflected to JS (applyTimeline),
 *  - JS playback events (seek/ended/state) are reflected back to [ui].
 */
class PreviewSyncManager(
    private val webgl: WebGLBridge,
    private val repo: PreviewTimelineRepository,
    private val scope: CoroutineScope,
) {
    private val _ui = MutableStateFlow(PreviewUiState())
    val ui: StateFlow<PreviewUiState> = _ui

    /** Push an incremental update into the timeline + mirror it to WebGL. */
    fun push(update: PreviewTimelineRepository.Update) {
        repo.push(update)
        // The repo collector (start()) mirrors to WebGL.
    }

    fun start() {
        scope.launch {
            repo.timeline.collect { t ->
                webgl.applyTimeline(repo.timelineJson())
                _ui.update {
                    it.copy(
                        timeline = t,
                        status = t.status,
                        timelineVersion = t.version,
                        durationMs = t.durationMs,
                    )
                }
            }
        }
    }

    // ---- WebGL -> Kotlin events -------------------------------------------
    fun onJsEvent(type: String, payloadJson: String) {
        when (type) {
            "state" -> {
                val status = payloadJson.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject["status"]?.toString()?.trim('"') }.getOrNull() }
                if (status != null) _ui.update { it.copy(status = status) }
            }
            "seek" -> {
                val ms = payloadJson.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject["positionMs"]?.toString()?.trim('"')?.toLong() ?: 0L }.getOrNull() ?: 0L }
                _ui.update { it.copy(positionMs = ms) }
            }
            "ended" -> {
                _ui.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
            }
            "ready" -> Unit
            else -> Unit
        }
    }

    // ---- playback ----------------------------------------------------------
    fun play() {
        webgl.play()
        _ui.update { it.copy(isPlaying = true) }
    }

    fun pause() {
        webgl.pause()
        _ui.update { it.copy(isPlaying = false) }
    }

    fun seekTo(positionMs: Long) {
        webgl.seek(positionMs)
        _ui.update { it.copy(positionMs = positionMs) }
    }
}