package com.movierecap.platform.flags

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Feature flags honored on-device. Defaults mirror the neon-db seed and are
 * constrained to hard-coded safe values: `auto_download_ai_models` is always
 * false, since model downloads are on-demand only by design. Flags never gate
 * authentication/security paths.
 */
class FeatureFlags(
    private val defaults: Map<String, Boolean> = mapOf(
        "resource_download_required" to true,
        "ai_jobs_enabled" to true,
        "webgl_preview_enabled" to true,
        // Never auto-download models, regardless of server flags.
        "auto_download_ai_models" to false,
    ),
) {
    private val _flags = MutableStateFlow(defaults)
    val flags: StateFlow<Map<String, Boolean>> = _flags

    fun isEnabled(key: String): Boolean = _flags.value[key] ?: defaults[key] ?: false
}