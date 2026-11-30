package com.movierecap.platform.ui.resource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.movierecap.platform.R
import com.movierecap.platform.downloader.DownloadState
import com.movierecap.platform.downloader.ResourceEntry
import com.movierecap.platform.downloader.ResourceManager
import com.movierecap.platform.downloader.ResourceManifest
import com.movierecap.platform.downloader.ResourcePack
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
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

    ResourceListContent(
        manifest = manifest,
        status = status.mapValues { it.value.state },
        error = error,
        downloadableFor = { resourceManager.canDownload(it) },
        onDownload = { entry ->
            scope.launch {
                runCatching { resourceManager.downloadManager.download(entry) }
                    .onFailure { error = it.message }
            }
        },
        onCancel = { id -> resourceManager.cancel(id) },
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResourceListContent(
    manifest: ResourceManifest?,
    status: Map<String, DownloadState>,
    error: String?,
    downloadableFor: (ResourceEntry) -> Boolean,
    onDownload: (ResourceEntry) -> Unit,
    onCancel: (String) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Resource downloads", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                "Post-install assets are fetched on demand. AI model artifacts are only downloaded after you confirm (storage/network checks first).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.lg),
            )
            if (error != null) {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                )
            }
            if (manifest == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(Spacing.xl),
                    horizontalArrangement = Arrangement.Center,
                ) { CircularProgressIndicator() }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = Spacing.lg,
                    end = Spacing.lg,
                    top = Spacing.sm,
                    bottom = Spacing.xl,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                manifest?.packs?.forEach { pack ->
                    item(key = pack.id) {
                        Text(pack.displayName ?: pack.id, style = MaterialTheme.typography.titleMedium)
                    }
                    items(pack.resources, key = { it.id }) { entry ->
                        ResourceRow(
                            entry = entry,
                            state = status[entry.id],
                            downloadable = downloadableFor(entry),
                            onDownload = { onDownload(entry) },
                            onCancel = { onCancel(entry.id) },
                        )
                    }
                }
            }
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
    androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(entry.name ?: entry.id, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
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
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToolButton("Download", onClick = onDownload, enabled = state != DownloadState.DOWNLOADING)
                    ToolButton("Cancel", onClick = onCancel, enabled = state == DownloadState.DOWNLOADING)
                }
            }
            if (entry.requires.isNotEmpty()) {
                Text("Requires: ${entry.requires.joinToString()}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Preview(name = "Resources 360x640 dark", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun ResourcesPreview() {
    val entry = ResourceEntry(
        id = "fonts",
        name = "Burmese subtitle font",
        version = "1",
        kind = "font",
        downloadUrl = "https://example.com/font.ttf",
    )
    MovieRecapTheme(darkTheme = true) {
        ResourceListContent(
            manifest = ResourceManifest(packs = listOf(ResourcePack(id = "essential", displayName = "Essential", resources = listOf(entry)))),
            status = mapOf("fonts" to DownloadState.DOWNLOADING),
            error = null,
            downloadableFor = { true },
            onDownload = {}, onCancel = {}, onBack = {},
        )
    }
}
