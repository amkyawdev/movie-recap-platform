package com.movierecap.platform.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Real on-device video preview (Media3 ExoPlayer) for the editor timeline so
 * "stream editing" has an actual picture. Plays [uri] (a SAF content:// or
 * file:// URI the user imported). Releases the player on dispose.
 */
/**
 * Plays the whole EDITED sequence (clips in timeline order) so the preview is
 * the actual composed result, not a single static clip.
 */
@Composable
fun VideoSequencePreview(uris: List<String>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }
    LaunchedEffect(uris) {
        if (uris.isEmpty()) {
            player.stop()
            player.clearMediaItems()
        } else {
            player.setMediaItems(uris.map { MediaItem.fromUri(it) })
            player.prepare()
            player.playWhenReady = false
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    Box(modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
        if (uris.isEmpty()) {
            Text("Import video clips to preview the edit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        } else {
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = true } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun VideoPreview(uri: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }

    LaunchedEffect(uri) {
        if (uri != null) {
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.playWhenReady = false
        } else {
            player.stop()
            player.clearMediaItems()
        }
    }
    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    Box(
        modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f),
        contentAlignment = Alignment.Center,
    ) {
        if (uri == null) {
            Text("No video selected — import a clip", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}