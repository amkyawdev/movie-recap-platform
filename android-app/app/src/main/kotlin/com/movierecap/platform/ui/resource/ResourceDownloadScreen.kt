package com.movierecap.platform.ui.resource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.movierecap.platform.downloader.DownloadState
import com.movierecap.platform.downloader.ResourceEntry
import com.movierecap.platform.downloader.ResourceManager
import com.movierecap.platform.downloader.ResourceManifest
import kotlinx.coroutines.launch

/**
 * Post-install resource manager UI: shows the manifest (essential/optional/AI),
 * per-resource status, download on demand, cancel and cancellation/retry.
 */
@Composable
fun ResourceDownloadScreen(
    resourceManager: ResourceManager,
    onBack: () -> Unit,
) {
    var manifest by remember { mutableStateOf<ResourceManifest?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val status by resourceManager.status.collectAsState()

    LaunchedEffect(Unit) {
        runCatching { resourceManager.refreshManifest() }
            .onSuccess { manifest = it }
            .onFailure { error = it.message }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedButton(onClick = onBack) { Text("← Back") }
        Text("Resource downloads", style = MaterialTheme.typography.headlineMedium)
        Text("Post-install assets are fetched on demand. AI model artifacts are only downloaded after you confirm (storage/network checks first).", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))

        if (error != null) {
            Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            manifest?.packs?.forEach { pack ->
                item(key = pack.id) {
                    Text(pack.displayName ?: pack.id, style = MaterialTheme.typography.titleMedium)
                }
                items(pack.resources, key = { it.id }) { entry ->
                    ResourceRow(
                        entry = entry,
                        state = status[entry.id]?.state,
                        downloadable = resourceManager.canDownload(entry),
                        onDownload = {
                            scope.launch {
                                runCatching { resourceManager.downloadManager.download(entry) }
                                    .onFailure { error = it.message }
                            }
                        },
                        onCancel = { resourceManager.cancel(entry.id) },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ResourceRow(
    entry: ResourceEntry,
    state: DownloadState?,
    downloadable: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(entry.name ?: entry.id, style = MaterialTheme.typography.bodyLarge)
                Text("v${entry.version} · ${entry.kind}", style = MaterialTheme.typography.labelSmall)
            }
            if (!downloadable) {
                Text(
                    "AI models run on the server (HuggingFace Inference API). Not downloaded to this device.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            } else {
                val label = when (state) {
                    DownloadState.ACTIVE -> "Installed"
                    DownloadState.DOWNLOADING -> "Downloading…"
                    DownloadState.VERIFYING -> "Verifying…"
                    DownloadState.INSTALLING -> "Installing…"
                    DownloadState.FAILED -> "Failed"
                    DownloadState.CANCELLED -> "Cancelled"
                    null, DownloadState.PENDING -> if (entry.optional) "Optional" else "Pending"
                }
                Text(label, style = MaterialTheme.typography.labelMedium)
                if (state == DownloadState.DOWNLOADING) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onDownload) { Text("Download") }
                    OutlinedButton(onClick = onCancel) { Text("Cancel") }
                }
            }
            if (entry.requires.isNotEmpty()) {
                Text("Requires: ${entry.requires.joinToString()}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}