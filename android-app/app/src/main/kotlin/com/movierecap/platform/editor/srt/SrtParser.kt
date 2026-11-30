package com.movierecap.platform.editor.srt

import kotlinx.serialization.Serializable

/**
 * One subtitle cue with resolved playback timing in milliseconds.
 *
 * `index` is a display-only ordinal; re-export renumbers cues so a project can
 * freely insert/delete/rewrite text without keeping stale block numbers.
 */
@Serializable
data class SrtCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)
}

object SrtTime {
    /** `HH:MM:SS,mmm -> ms`; also tolerates `HH:MM:SS.mmm` (WebVTT style) and short times. */
    fun parse(raw: String): Long? {
        val t = raw.trim().replace('.', ',')
        if (t.isEmpty()) return null
        val parts = t.split(':')
        if (parts.size !in 2..3) return null
        val last = parts.last().split(',')
        if (last.size !in 1..2) return null
        val sec = last[0].toIntOrNull() ?: return null
        val ms = if (last.size == 2) last[1].take(3).padEnd(3, '0').toIntOrNull() ?: 0 else 0
        val min = parts.getOrNull(parts.size - 2)?.toIntOrNull() ?: return null
        val hour = parts.getOrNull(parts.size - 3)?.toIntOrNull() ?: 0
        if (hour < 0 || min < 0 || min > 59 || sec < 0 || sec > 59 || ms !in 0..999) return null
        return hour * 3600_000L + min * 60_000L + sec * 1_000L + ms
    }

    /** `ms -> HH:MM:SS,mmm` used when writing SRT files. */
    fun format(ms: Long): String {
        val v = ms.coerceAtLeast(0)
        val h = v / 3600_000L
        val m = (v % 3600_000L) / 60_000L
        val s = (v % 60_000L) / 1_000L
        val milli = v % 1_000L
        return String.format("%02d:%02d:%02d,%03d", h, m, s, milli)
    }
}

/**
 * Minimal, tolerant SRT parser (no third-party deps). Handles:
 *  - UTF-8 BOM and mixed line endings
 *  - missing/ignored leading cue numbers
 *  - multi-line cue text
 *  - malformed blocks (skipped, tallied in [ParseResult.skipped])
 *
 * It intentionally does not guess when a block is ambiguous; a cue with an
 * invalid timestamp is dropped rather than producing nonsense timings.
 */
object SrtParser {

    data class ParseResult(
        val cues: List<SrtCue>,
        val skipped: Int,
    )

    fun parse(content: String): ParseResult {
        // Strip UTF-8 BOM (raw EF BB BF bytes) then normalise line endings.
        val noBom = content.removePrefix("\uFEFF")
        val text = noBom.trim().replace("\r\n", "\n").replace('\r', '\n')
        val blocks = text.split(Regex("\n\\s*\n"))
        val cues = ArrayList<SrtCue>()
        var skipped = 0
        for (rawBlock in blocks) {
            val block = rawBlock.trim()
            if (block.isEmpty()) continue
            val lines = block.lines()
            // Find the timing line (contains `-->`).
            val timingIdx = lines.indexOfFirst { it.contains("-->") }
            if (timingIdx == -1) {
                skipped++
                continue
            }
            val arrow = lines[timingIdx].split("-->")
            if (arrow.size < 2) {
                skipped++
                continue
            }
            val timingRest = arrow[1].substringBefore("position:").substringBefore("line:")
            val start = SrtTime.parse(arrow[0])
            val end = SrtTime.parse(timingRest)
            if (start == null || end == null || end <= start) {
                skipped++
                continue
            }
            val index = if (timingIdx > 0) lines[timingIdx - 1].trim().toIntOrNull() else null
            val textLines = lines.drop(timingIdx + 1).filter { it.isNotBlank() }
            val body = textLines.joinToString("\n").trim().takeIf { it.isNotEmpty() } ?: continue
            cues.add(SrtCue(index = index ?: cues.size + 1, startMs = start, endMs = end, text = body))
        }
        return ParseResult(cues.sortedBy { it.startMs }, skipped)
    }

    /** Formats cues back to SRT, renumbering sequentially and clamping end>=start. */
    fun toSrt(cues: List<SrtCue>): String = buildString {
        val sorted = cues.sortedBy { it.startMs }
        sorted.forEachIndexed { i, cue ->
            val endMs = maxOf(cue.endMs, cue.startMs)
            if (i > 0) append('\n')
            append(i + 1).append('\n')
            append(SrtTime.format(cue.startMs)).append(" --> ").append(SrtTime.format(endMs)).append('\n')
            append(cue.text.trim()).append('\n')
        }
    }
}