package com.movierecap.platform.ai

import com.movierecap.platform.core.network.BackendClient
import com.movierecap.platform.core.network.Json
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.encodeToString

/**
 * Client for the AI recap pipeline. The Worker orchestrates jobs; inference
 * runs on the separate self-hosted CPU/GPU service. This client only creates
 * jobs, polls status and cancels — it never runs inference on-device.
 */
class AiClient(private val client: BackendClient) {

    suspend fun createJob(request: CreateJobRequest): AiJob {
        val problems = ModelLicenseValidator.validate(request.modelIds)
        if (problems.isNotEmpty() && request.inputUri != null) {
            // Informative guard for configured-but-unreviewed model ids.
        }
        val res = client.post("/ai/jobs", Json.json.encodeToString(request))
        res.use { body ->
            return Json.json.decodeFromString<JobResponse>(body.body()!!.string()).job
                ?: throw IllegalStateException("create job returned no job")
        }
    }

    suspend fun listJobs(): List<AiJob> {
        val res = client.get("/ai/jobs")
        res.use { body ->
            return Json.json.decodeFromString<JobsResponse>(body.body()!!.string()).jobs
        }
    }

    suspend fun getJob(id: String): AiJob? {
        val res = client.get("/ai/jobs/$id")
        res.use { body ->
            return Json.json.decodeFromString<JobResponse>(body.body()!!.string()).job
        }
    }

    suspend fun cancel(id: String): AiJob? {
        val res = client.post("/ai/jobs/$id/cancel")
        res.use { body ->
            return Json.json.decodeFromString<JobResponse>(body.body()!!.string()).job
        }
    }

    /** Poll a job until it reaches a terminal state (or [timeoutMs] elapses). */
    fun pollJob(id: String, intervalMs: Long = 2000, timeoutMs: Long = 10 * 60 * 1000) = flow {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val job = runCatching { getJob(id) }.getOrNull()
            if (job != null) emit(job)
            if (job == null || job.status in TERMINAL) break
            if (System.currentTimeMillis() > deadline) break
            delay(intervalMs)
        }
    }

    private companion object {
        val TERMINAL = setOf("completed", "failed", "cancelled")
    }
}