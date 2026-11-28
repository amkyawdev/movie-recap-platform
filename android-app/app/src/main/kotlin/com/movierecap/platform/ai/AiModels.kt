package com.movierecap.platform.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class CreateJobRequest(
    val jobType: String, // recap | transcribe | summarize | narrate | scene_analysis
    val inputUri: String? = null,
    val inputMetadata: JsonObject = JsonObject(emptyMap()),
    val modelIds: Map<String, String> = emptyMap(),
)

@Serializable
data class AiJob(
    val id: String = "",
    val jobType: String = "",
    val status: String = "queued", // queued|running|completed|failed|cancelled|retry|awaiting_device
    val stage: String = "import",
    val progress: Double = 0.0,
    val outputMetadata: JsonObject = JsonObject(emptyMap()),
    val modelIds: Map<String, String> = emptyMap(),
    val error: String? = null,
)

@Serializable
data class JobsResponse(val jobs: List<AiJob> = emptyList())

@Serializable
data class JobResponse(val job: AiJob? = null)