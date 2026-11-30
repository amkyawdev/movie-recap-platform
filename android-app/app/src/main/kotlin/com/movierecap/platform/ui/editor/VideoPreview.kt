package com.movierecap.platform.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Plays the whole EDITED sequence (clips in timeline order). The caller's
 * [modifier] controls the size (editor gives weight(1f) for a BIG player).
 * Uses compact custom controls instead of the large default controller.
 */
@Composable
fun VideoSequencePreview(uris: List<String>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }
    var playing by remember { mutableStateOf(false) }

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

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (uris.isEmpty()) {
            Text("Import video clips to preview", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        } else {
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize()) {
                OutlinedButton(
                    onClick = { if (playing) player.pause() else player.play() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color(0x99000000), RoundedCornerShape(50)),
                ) { Text(if (playing) "⏸" else "▶", fontSize = 14.sp) }
            }
        }
    }
}