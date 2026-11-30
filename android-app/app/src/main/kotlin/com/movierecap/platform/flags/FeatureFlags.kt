package com.movierecap.platform.flags

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Feature flags honored on-device. Defaults mirror the neon-db seed. Flags
 * never gate authentication/security paths.
 *
 * Note: there is no on-device model flag at all — AI (including TTS) runs via
 * the backend / HuggingFace Inference API, so no model download is ever wanted
 * client-side.
 */
class FeatureFlags(
    private val defaults: Map<String, Boolean> = mapOf(
        "resource_download_required" to true,
        "ai_jobs_enabled" to true,
        "webgl_preview_enabled" to true,
    ),
) {
    private val _flags = MutableStateFlow(defaults)
    val flags: StateFlow<Map<String, Boolean>> = _flags

    fun isEnabled(key: String): Boolean = _flags.value[key] ?: defaults[key] ?: false
}