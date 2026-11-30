package com.movierecap.platform.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.delay

/**
 * Plays the whole EDITED sequence (clips in timeline order) and draws the
 * subtitle cue that is active at the current position, so what you edit is what
 * you see. The caller's [modifier] controls the size (the editor gives it
 * weight(1f) in portrait and a column in landscape).
 *
 * Cue timing uses project-timeline milliseconds: the player position is offset
 * by [timelineStartMs] (the earliest played clip start). Clips are imported at
 * startMs = 0 and appended in order, so this matches the burn-in layer
 * ([com.movierecap.platform.editor.engine.SubtitleTextOverlay]) for the normal
 * case; gaps/trims between clips are not modelled in the preview.
 */
@Composable
fun VideoSequencePreview(
    uris: List<String>,
    modifier: Modifier = Modifier,
    subtitles: List<SrtCue> = emptyList(),
    subtitleStyle: SubtitleStyle = SubtitleStyle(),
    timelineStartMs: Long = 0L,
) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }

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

    // Position is polled: the cue overlay needs ~10fps resolution, not a frame
    // callback per frame.
    LaunchedEffect(player) {
        while (true) {
            positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
            delay(100)
        }
    }

    val activeCue = activeCueAt(subtitles, positionMs + timelineStartMs)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (uris.isEmpty()) {
            Text(
                "Import video clips to preview",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        } else {
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize()) {
                IconButton(
                    onClick = { if (playing) player.pause() else player.play() },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .background(Color(0x99000000), CircleShape),
                ) {
                    Icon(
                        imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause preview" else "Play preview",
                        tint = Color.White,
                    )
                }
                if (activeCue != null) {
                    SubtitleOverlay(cue = activeCue, style = subtitleStyle)
                }
            }
        }
    }
}

/**
 * Cue visible at [timeMs] of the project timeline (start inclusive, end
 * exclusive). Mirrors the selection rule used by the export burn-in layer.
 */
internal fun activeCueAt(cues: List<SrtCue>, timeMs: Long): SrtCue? =
    cues.firstOrNull { timeMs >= it.startMs && timeMs < it.endMs }

/**
 * Subtitle text at the configured position/size. The export pipeline fixes its
 * own font size, so the preview scales the configured sp by the preview height
 * to stay representative instead of using raw pixels.
 */
@Composable
private fun SubtitleOverlay(cue: SrtCue, style: SubtitleStyle) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = (maxHeight / 400.dp).coerceIn(0.5f, 1.6f)
        Text(
            text = cue.text,
            color = Color(style.colorArgb),
            fontSize = (style.fontSizeSp * scale).sp,
            fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(
                    when (style.alignment) {
                        "top" -> Alignment.TopCenter
                        "center" -> Alignment.Center
                        else -> Alignment.BottomCenter
                    },
                )
                .padding(horizontal = 12.dp, vertical = 20.dp),
        )
    }
}
