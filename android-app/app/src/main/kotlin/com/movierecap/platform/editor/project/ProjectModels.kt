package com.movierecap.platform.editor.project

import com.movierecap.platform.editor.srt.SrtCue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Subtitle rendering style. Values are editor-side defaults; the final MP4
 *  renderer is responsible for applying them (and for exporting an SRT with a
 *  matching style when possible). */
@Serializable
data class SubtitleStyle(
    val fontSizeSp: Int = 26,
    val colorArgb: Long = 0xFFFFFFFF,
    val alignment: String = "bottom", // bottom | center | top
    val posX: Float = 0f,             // -1..1, 0 = center of the safe area
    val posY: Float = 0f,             // -1..1, 0 = baseline position
    val bold: Boolean = true,
    val fontFamily: String = "default", // default | serif | monospace | condensed
    val overlayArgb: Long = 0x00000000, // subtitle background box; 0 = none
)

/** A media clip placed on the project timeline. `kind` is one of
 *  video | image | audio | voice | sfx. */
@Serializable
data class ProjectClip(
    val id: String,
    val name: String,
    val kind: String,            // video | image | audio | voice | sfx
    val uri: String? = null,     // content:// or file:// (access via SAF permission)
    val startMs: Long = 0,
    val trimInMs: Long = 0,
    val trimOutMs: Long = 0,     // 0 = until source ends
    val volume: Float = 1f,      // 0..1
    val opacity: Float = 1f,     // 0..1 (video/image overlays)
    val scale: Float = 1f,
    val enabled: Boolean = true,
) {
    val trimmedEndMs: Long get() = if (trimOutMs > 0) trimOutMs else trimInMs + startMs.coerceAtLeast(0)
}

/**
 * A local, self-contained editing project. Everything needed to reconstruct
 * the timeline lives in this object, so a project can be persisted as JSON and
 * later handed to the Media3 exporter without backend involvement.
 */
@Serializable
data class MediaProject(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val width: Int = 1920,
    val height: Int = 1080,
    val clips: List<ProjectClip> = emptyList(),
    val subtitles: List<SrtCue> = emptyList(),
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
) {
    val durationMs: Long
        get() = clips.maxOfOrNull { it.startMs + it.trimmedEndMs } ?: 0L

    val hasVisibleVideo: Boolean get() = clips.any { it.enabled && it.kind == "video" }
}

/**
 * In-memory editing session over a [MediaProject] with full undo/redo.
 *
 * Every mutating operation snapshots the previous project and pushes it onto
 * the undo stack; redo replays snapshots. Snapshots are immutable values, so
 * history never shares mutable state with the live project.
 */
class EditSession(initial: MediaProject) {

    private var now: () -> Long = { System.currentTimeMillis() }
    private var current: MediaProject = initial.copy(updatedAtMs = initial.updatedAtMs)
    private val undoStack = ArrayDeque<MediaProject>()
    private val redoStack = ArrayDeque<MediaProject>()

    val project: MediaProject get() = current

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** Replaces the project wholesale (e.g. load from disk); clears history. */
    fun replace(project: MediaProject) {
        current = project
        undoStack.clear()
        redoStack.clear()
    }

    private fun commit(next: MediaProject) {
        if (next == current) return
        undoStack.addLast(current.copy(updatedAtMs = current.updatedAtMs))
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        current = next.copy(updatedAtMs = now())
    }

    fun setName(name: String) = commit(current.copy(name = name.trim().ifEmpty { current.name }))

    /** Aspect ratio + resolution (export canvas size). */
    fun setVideoSize(width: Int, height: Int) = commit(current.copy(width = width, height = height))

    fun addClip(clip: ProjectClip) = commit(current.copy(clips = current.clips + clip))

    fun updateClip(id: String, transform: (ProjectClip) -> ProjectClip) {
        val next = current.clips.map { if (it.id == id) transform(it) else it }
        commit(current.copy(clips = next))
    }

    fun removeClip(id: String) = commit(current.copy(clips = current.clips.filterNot { it.id == id }))

    /** Moves a clip to a new start time, keeping it in positional order. */
    fun moveClip(id: String, newStartMs: Long) = updateClip(id) {
        it.copy(startMs = newStartMs.coerceAtLeast(0))
    }

    /** Reorders a clip within the timeline list (drag-to-reorder support). */
    fun reorderClip(id: String, by: Int): Boolean {
        val idx = current.clips.indexOfFirst { it.id == id }
        val target = idx + by
        if (idx == -1 || target !in current.clips.indices) return false
        val list = current.clips.toMutableList()
        val clip = list.removeAt(idx)
        list.add(target, clip)
        commit(current.copy(clips = list))
        return true
    }

    /** Cut: splits a clip into two halves at its trim-range midpoint. */
    fun splitClipAtHalf(id: String): Boolean {
        val idx = current.clips.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val c = current.clips[idx]
        val inMs = c.trimInMs
        val outMs = if (c.trimOutMs > c.trimInMs) c.trimOutMs else c.trimInMs + 5_000L
        if (outMs - inMs < 200L) return false
        val mid = inMs + (outMs - inMs) / 2
        val first = c.copy(trimOutMs = mid)
        val second = c.copy(
            id = java.util.UUID.randomUUID().toString(),
            trimInMs = mid,
            startMs = c.startMs + (mid - inMs),
        )
        val list = current.clips.toMutableList()
        list[idx] = first
        list.add(idx + 1, second)
        commit(current.copy(clips = list))
        return true
    }

    fun setSubtitles(cues: List<SrtCue>) = commit(current.copy(subtitles = cues))

    fun updateSubtitle(index: Int, text: String) = commit(
        current.copy(subtitles = current.subtitles.mapIndexed { i, c -> if (i == index) c.copy(text = text) else c }),
    )

    fun setSubtitleStyle(style: SubtitleStyle) = commit(current.copy(subtitleStyle = style))

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(current)
        current = undoStack.removeLast()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(current)
        current = redoStack.removeLast()
    }

    fun reset(project: MediaProject) {
        current = project
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        const val MAX_HISTORY = 64

        fun json(): Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

        fun serialize(project: MediaProject): String = json().encodeToString(MediaProject.serializer(), project)

        fun deserialize(encoded: String): MediaProject =
            json().decodeFromString(MediaProject.serializer(), encoded)
    }
}