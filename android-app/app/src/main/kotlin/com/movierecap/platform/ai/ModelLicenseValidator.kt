package com.movierecap.platform.ai

/**
 * Validates the configured model choices BEFORE a job is created or a model is
 * downloaded. The Worker's AiJobHandler performs the same validation server-side;
 * this is the on-device documentation/guard. Licenses and hardware hints are
 * reviewed at bind time (see docs/AI_RECAP_PIPELINE.md) — nothing here executes
 * models or downloads them.
 */
object ModelLicenseValidator {

    data class ModelSpec(
        val id: String,
        val license: String,
        val minRamGb: Int,
        val notes: String,
    )

    /** Supported configurations. Add new entries after license/hardware review. */
    val supported: Map<String, ModelSpec> = mapOf(
        "whisper" to ModelSpec(
            id = "openai/whisper-large-v3-turbo",
            license = "MIT (OpenAI Whisper)",
            minRamGb = 8,
            notes = "Speech transcription; configurable via AI_INFERENCE_MODELS env.",
        ),
        "summarization" to ModelSpec(
            id = "google/mt5-base",
            license = "Apache-2.0 (mT5)",
            minRamGb = 4,
            notes = "Narrative summarization; any HF summarization model may be substituted.",
        ),
        "tts" to ModelSpec(
            id = "coqui/XTTS-v2",
            license = "Coqui Public Model License 1.0.0 (non-commercial) — verify before commercial use.",
            minRamGb = 6,
            notes = "Narration voice. Substitution requires a compatible TTS model.",
        ),
        "vision" to ModelSpec(
            id = "openai/clip-vit-large-patch14",
            license = "MIT (OpenAI CLIP)",
            minRamGb = 4,
            notes = "Frame/scene analysis; any configured vision model may be substituted.",
        ),
    )

    /** Returns a list of human-readable problems; empty means OK. */
    fun validate(modelIds: Map<String, String>): List<String> {
        val problems = mutableListOf<String>()
        for ((role, configuredId) in modelIds) {
            val spec = supported[role]
            if (spec == null) {
                problems.add("Unknown model role: $role")
                continue
            }
            if (configuredId != spec.id) {
                problems.add("$role: '$configuredId' differs from the reviewed default '${spec.id}'. Re-validate license + hardware.")
            }
        }
        return problems
    }
}