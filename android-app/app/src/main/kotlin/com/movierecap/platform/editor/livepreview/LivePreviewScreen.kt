package com.movierecap.platform.editor.livepreview

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope

/**
 * WebGL incremental live preview. Hosts the bundled preview page (Three.js)
 * and mirrors the Kotlin timeline to it. This is a PREVIEW, not the exporter.
 */
@Composable
fun LivePreviewScreen(repo: PreviewTimelineRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val holder = remember { LivePreviewHolder(context, repo, scope) }

    DisposableEffect(Unit) {
        holder.start()
        onDispose { holder.destroy() }
    }

    val uiState by holder.syncManager.ui.collectAsState()

    Column(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { holder.webView },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        PreviewControls(
            isPlaying = uiState.isPlaying,
            positionMs = uiState.positionMs,
            durationMs = uiState.durationMs,
            status = uiState.status,
            onPlay = holder.syncManager::play,
            onPause = holder.syncManager::pause,
            onSeek = holder.syncManager::seekTo,
        )
    }
}

@Composable
private fun PreviewControls(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    status: String,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Preview · $status", style = MaterialTheme.typography.labelMedium)
        val progress = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = { if (isPlaying) onPause() else onPlay() }) {
                Text(if (isPlaying) "Pause" else "Play")
            }
        }
    }
}

/** Holds a WebView + WebGLBridge + PreviewSyncManager for the screen lifetime. */
private class LivePreviewHolder(
    context: android.content.Context,
    repo: PreviewTimelineRepository,
    scope: CoroutineScope,
) {
    val webView: WebView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private val bridge: WebGLBridge = WebGLBridge(webView) { type, payload -> syncManager.onJsEvent(type, payload) }
    val syncManager: PreviewSyncManager = PreviewSyncManager(bridge, repo, scope)

    fun start() = syncManager.start()

    fun destroy() {
        bridge.destroy()
        webView.destroy()
    }
}