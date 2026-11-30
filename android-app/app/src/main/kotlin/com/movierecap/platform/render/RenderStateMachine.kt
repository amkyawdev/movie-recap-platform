package com.movierecap.platform.render

/**
 * Lifecycle of a single native MP4 export run.
 *
 * The state machine is intentionally strict: it models only meaningful
 * transitions so the UI can never show a contradictory state (e.g. progress on
 * a cancelled render). It is pure Kotlin so it is unit-testable without a
 * device.
 */
enum class RenderPhase { IDLE, PREPARING, RUNNING, COMPLETED, FAILED, CANCELLED }

data class RenderProgress(
    val phase: RenderPhase = RenderPhase.IDLE,
    val progress: Int = 0,
    val projectName: String? = null,
    val message: String? = null,
    val startedAtMs: Long = 0,
    val finishedAtMs: Long = 0,
    val outputPath: String? = null,
    val error: String? = null,
) {
    val isActive: Boolean get() = phase == RenderPhase.PREPARING || phase == RenderPhase.RUNNING
    val isTerminal: Boolean get() = phase in TERMINAL
    val canStart: Boolean get() = !isActive

    companion object {
        val TERMINAL = setOf(RenderPhase.COMPLETED, RenderPhase.FAILED, RenderPhase.CANCELLED)
    }
}

/**
 * Pure render-state holder. Valid transitions:
 *   IDLE/PREPARING/RUNNING/TERMINAL -> PREPARING (start a run)
 *   PREPARING -> RUNNING
 *   RUNNING -> COMPLETED | FAILED | CANCELLED
 *   PREPARING -> FAILED | CANCELLED
 */
class RenderStateMachine(initial: RenderProgress = RenderProgress()) {

    var current: RenderProgress = initial
        private set

    /** Begins a new export run. Idempotent if called while already active. */
    fun start(projectName: String): RenderProgress {
        if (current.isActive) return current
        current = RenderProgress(
            phase = RenderPhase.PREPARING,
            progress = 0,
            projectName = projectName,
            startedAtMs = System.currentTimeMillis(),
            message = "Preparing",
        )
        return current
    }

    /** Signals that the transformer began producing frames. */
    fun running(message: String = "Rendering"): RenderProgress {
        if (current.phase != RenderPhase.PREPARING) return current
        current = current.copy(phase = RenderPhase.RUNNING, message = message)
        return current
    }

    /** Reports integer progress (0..100); only meaningful while RUNNING. */
    fun report(percent: Int): RenderProgress {
        if (current.phase != RenderPhase.RUNNING) return current
        current = current.copy(progress = percent.coerceIn(0, 100))
        return current
    }

    fun complete(outputPath: String): RenderProgress {
        check(current.phase == RenderPhase.RUNNING) { "complete() requires RUNNING, was ${current.phase}" }
        current = current.copy(
            phase = RenderPhase.COMPLETED,
            progress = 100,
            outputPath = outputPath,
            finishedAtMs = System.currentTimeMillis(),
            message = "Completed",
        )
        return current
    }

    fun fail(error: String): RenderProgress {
        if (!current.isActive) return current
        current = current.copy(
            phase = RenderPhase.FAILED,
            finishedAtMs = System.currentTimeMillis(),
            error = error,
            message = "Failed",
        )
        return current
    }

    fun cancel(): RenderProgress {
        if (!current.isActive) return current
        current = current.copy(
            phase = RenderPhase.CANCELLED,
            finishedAtMs = System.currentTimeMillis(),
            message = "Cancelled",
        )
        return current
    }

    /** Resets to idle, discarding the last run's detail. */
    fun reset() {
        current = RenderProgress()
    }
}