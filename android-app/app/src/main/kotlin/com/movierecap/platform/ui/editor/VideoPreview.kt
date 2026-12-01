package com.movierecap.platform.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.movierecap.platform.editor.project.SubtitleStyle
import com.movierecap.platform.editor.srt.SrtCue
import java.util.Locale
import kotlinx.coroutines.delay

private const val SEEK_STEP_MS = 5_000L

/**
 * Plays the whole EDITED sequence (clips in timeline order) and draws the
 * subtitle cue that is active at the current position, so what you edit is what
 * you see. The player area keeps the project aspect ratio, which is what makes
 * the subtitle land in the same place as it will in the exported MP4.
 *
 * Cue timing uses project-timeline milliseconds: the player position is offset
 * by [timelineStartMs] (the earliest played clip start).
 */
@Composable
fun VideoSequencePreview(
    uris: List<String>,
    modifier: Modifier = Modifier,
    subtitles: List<SrtCue> = emptyList(),
    subtitleStyle: SubtitleStyle = SubtitleStyle(),
    timelineStartMs: Long = 0L,
    videoAspect: Float = 16f / 9f,
) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }

    LaunchedEffect(uris) {
        if (uris.isEmpty()) {
            player.stop(); player.clearMediaItems()
        } else {
            player.setMediaItems(uris.map { MediaItem.fromUri(it) })
            player.prepare()
            player.playWhenReady = false
        }
    }

    // Position/duration are polled: the cue overlay and the seek bar need ~10fps
    // resolution, not a callback per frame.
    LaunchedEffect(player) {
        while (true) {
            positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
            val d = runCatching { player.duration }.getOrDefault(0L)
            if (d > 0L) durationMs = d
            delay(100)
        }
    }

    val activeCue = activeCueAt(subtitles, positionMs + timelineStartMs)
    val aspect = if (videoAspect > 0f) videoAspect else 16f / 9f

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (uris.isEmpty()) {
            Text(
                "Import video clips to preview",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The picture keeps its own aspect ratio and the transport sits
                // BELOW it, so no control ever covers the movie.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .aspectRatio(aspect, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black),
                ) {
                    AndroidView(
                        factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (activeCue != null) {
                        SubtitleOverlay(cue = activeCue, style = subtitleStyle)
                    }
                }
                PlayerControls(
                    playing = playing,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    onTogglePlay = {
                        if (playing) {
                            player.pause()
                        } else {
                            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                            player.play()
                        }
                    },
                    onSeekBy = { delta ->
                        val target = (player.currentPosition + delta).coerceIn(0L, maxOf(0L, durationMs))
                        player.seekTo(target)
                        positionMs = target
                    },
                    onSeekTo = { ms -> player.seekTo(ms); positionMs = ms },
                )
            }
        }
    }
}

/** Play/pause, ±5 s and a seek bar over the video, above the subtitles. */
@Composable
private fun PlayerControls(
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onSeekBy(-SEEK_STEP_MS) }) {
            Icon(Icons.Filled.Replay5, contentDescription = "Back 5 seconds", tint = MaterialTheme.colorScheme.onSurface)
        }
        IconButton(onClick = onTogglePlay) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Pause preview" else "Play preview",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        IconButton(onClick = { onSeekBy(SEEK_STEP_MS) }) {
            Icon(Icons.Filled.Forward5, contentDescription = "Forward 5 seconds", tint = MaterialTheme.colorScheme.onSurface)
        }
        val max = maxOf(durationMs, 1L)
        Slider(
            value = positionMs.coerceIn(0L, max).toFloat(),
            onValueChange = { onSeekTo(it.toLong()) },
            valueRange = 0f..max.toFloat(),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${formatClock(positionMs)} / ${formatClock(durationMs)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, end = 4.dp),
        )
    }
}

private fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

/**
 * Cue visible at [timeMs] of the project timeline (start inclusive, end
 * exclusive). Mirrors the selection rule used by the export burn-in layer.
 */
internal fun activeCueAt(cues: List<SrtCue>, timeMs: Long): SrtCue? =
    cues.firstOrNull { timeMs >= it.startMs && timeMs < it.endMs }

/**
 * Subtitle text at the configured position/size/colour/font, with an optional
 * background box. The export pipeline fixes its own font size, so the preview
 * scales the configured sp by the preview height to stay representative.
 */
@Composable
private fun SubtitleOverlay(cue: SrtCue, style: SubtitleStyle) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = (maxHeight / 400.dp).coerceIn(0.5f, 1.6f)
        val dx = style.posX.coerceIn(-1f, 1f) * maxWidth.value * 0.4f
        val dy = style.posY.coerceIn(-1f, 1f) * maxHeight.value * 0.4f
        val boxed = style.overlayArgb != 0L
        Text(
            text = cue.text,
            color = Color(style.colorArgb),
            fontSize = (style.fontSizeSp * scale).sp,
            fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
            fontFamily = when (style.fontFamily) {
                "serif" -> FontFamily.Serif
                "monospace" -> FontFamily.Monospace
                "condensed" -> FontFamily.SansSerif
                else -> FontFamily.Default
            },
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(
                    when (style.alignment) {
                        "top" -> Alignment.TopCenter
                        "center" -> Alignment.Center
                        else -> Alignment.BottomCenter
                    },
                )
                .offset(x = dx.dp, y = dy.dp)
                .then(
                    if (boxed) {
                        Modifier
                            .background(Color(style.overlayArgb), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    } else {
                        Modifier.padding(horizontal = 12.dp, vertical = 20.dp)
                    },
                ),
        )
    }
}
