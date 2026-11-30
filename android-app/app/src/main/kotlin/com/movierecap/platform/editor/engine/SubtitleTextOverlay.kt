package com.movierecap.platform.editor.engine

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.TextOverlay
import com.movierecap.platform.editor.SubtitleCue

/**
 * Per-cue subtitle burn-in layer driven by Media3 `TextOverlay`.
 *
 * [getText] receives the presentation time (µs) inside a scene and returns the
 * subtitle text active at that project time (absolute time = scene start +
 * position within the scene). Cues outside the scene produce an empty
 * [SpannableString], so nothing is drawn.
 *
 * NOTE (see [VideoExportPipeline.ENABLE_SUBTITLE_TEXT_OVERLAY]): this compiles
 * and the cue-selection logic is unit-tested, but the GPU overlay has NOT been
 * verified on a physical device in this sandbox. It is off by default until
 * confirmed on hardware.
 */
@OptIn(UnstableApi::class)
class SubtitleTextOverlay(
    private val sceneStartMs: Long,
    private val sceneEndMs: Long,
    cues: List<SubtitleCue>,
) : TextOverlay() {

    /** Cues overlapping this scene's time window. */
    private val cues = cues
        .filter { it.endMs > sceneStartMs && it.startMs < sceneEndMs }
        .sortedBy { it.startMs }

    override fun getText(timeUs: Long): SpannableString {
        val t = sceneStartMs + timeUs / 1_000L
        val cue = cues.firstOrNull { t >= it.startMs && t < it.endMs } ?: return SpannableString("")
        return SpannableString(cue.text).apply {
            setSpan(ForegroundColorSpan(0xFFFFFFFF.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}