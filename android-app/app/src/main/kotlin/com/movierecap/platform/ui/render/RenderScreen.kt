package com.movierecap.platform.ui.render

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import com.movierecap.platform.ui.theme.GlassCard as Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.FileProvider
import com.movierecap.platform.R
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.render.RenderPhase
import com.movierecap.platform.render.RenderProgress
import com.movierecap.platform.render.RenderRecord
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer

/**
 * Render page: pick a local project, export it with the native Media3
 * pipeline, watch live status (real Transformer progress, not a fake bar),
 * cancel it, and review the local render history.
 */
@Composable
fun RenderScreen(
    container: AppContainer,
    initialProjectId: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val controller = remember { container.renderController }
    var selectedId by rememberSaveable { mutableStateOf(initialProjectId) }
    var projects by remember { mutableStateOf(container.projectRepository.list()) }
    var message by remember { mutableStateOf<String?>(null) }
    var showOutputPath by rememberSaveable { mutableStateOf(false) }

    // RenderController exposes a plain mutable state holder (no Flow/State), so
    // live status still has to be sampled. Only assign when the list actually
    // changed to avoid pointless recomposition.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            tick++
            val latest = container.projectRepository.list()
            if (latest != projects) projects = latest
            delay(400)
        }
    }

    // Reading `tick` re-reads the controller's non-observable state holder, so
    // live progress actually refreshes (a write-only tick never recomposed).
    val state = remember(tick) { controller.stateMachine.current }
    val records = controller.history.records
    val selected = projects.firstOrNull { it.id == selectedId }
    val outputBytes = outputBytes(state.outputPath)

    RenderContent(
        projects = projects,
        selectedId = selectedId,
        state = state,
        records = records,
        outputBytes = outputBytes,
        message = message,
        showOutputPath = showOutputPath,
        onToggleOutputPath = { showOutputPath = !showOutputPath },
        onSelect = { selectedId = it },
        onRender = {
            val project = selected ?: return@RenderContent
            val ts = System.currentTimeMillis()
            val out = File(context.filesDir, "render/${sanitize(project.name)}_$ts.mp4").absolutePath
            controller.render(project, out)
        },
        onCancel = { controller.cancel() },
        onDeleteRecord = { controller.removeRecord(it) },
        onShare = { path ->
            if (path != null) shareOutput(context, path) else message = "Output file is missing."
        },
    )
}

@Composable
fun RenderContent(
    projects: List<MediaProject>,
    selectedId: String?,
    state: RenderProgress,
    records: List<RenderRecord>,
    outputBytes: Long,
    message: String?,
    showOutputPath: Boolean,
    onToggleOutputPath: () -> Unit,
    onSelect: (String) -> Unit,
    onRender: () -> Unit,
    onCancel: () -> Unit,
    onDeleteRecord: (String) -> Unit,
    onShare: (String?) -> Unit,
) {
    val selected = projects.firstOrNull { it.id == selectedId }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        item { Text("Select a project to render", style = MaterialTheme.typography.titleSmall) }

        if (projects.isEmpty()) {
            item {
                Text(
                    "No projects yet. Build one in the Movie Editor first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(projects, key = { it.id }) { p ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(p.id) },
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selectedId == p.id, onClick = { onSelect(p.id) })
                    Column(Modifier.weight(1f).padding(start = Spacing.xs)) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${p.clips.count { it.kind == "video" }} video · ${p.durationMs / 1000}s",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                ToolButton(
                    label = if (state.isActive) "Rendering…" else "Render MP4",
                    onClick = onRender,
                    enabled = selected != null && !state.isActive,
                    primary = true,
                    modifier = Modifier.weight(1f),
                )
                if (state.isActive) {
                    ToolButton(stringResource(R.string.action_cancel), onClick = onCancel)
                }
            }
        }

        item {
            StatusCard(
                state = state,
                outputBytes = outputBytes,
                showOutputPath = showOutputPath,
                onToggleOutputPath = onToggleOutputPath,
            )
        }

        if (state.phase == RenderPhase.COMPLETED && state.outputPath != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToolButton(stringResource(R.string.action_share), onClick = { onShare(state.outputPath) }, icon = Icons.Filled.Share)
                }
            }
        }
        if (message != null) {
            item { Text(message, color = MaterialTheme.colorScheme.error) }
        }

        item {
            Text(
                "Local render history (${records.size})",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
        if (records.isEmpty()) {
            item {
                Text(
                    "Nothing rendered yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(records, key = { it.id }) { record ->
            HistoryRow(record = record, onDelete = { onDeleteRecord(record.id) })
        }
    }
}

private fun sanitize(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_")

private fun outputBytes(path: String?): Long =
    path?.let { runCatching { File(it).length() }.getOrDefault(0L) } ?: 0L

private fun RenderPhase.label(): String = when (this) {
    RenderPhase.IDLE -> "Idle"
    RenderPhase.PREPARING -> "Preparing"
    RenderPhase.RUNNING -> "Rendering"
    RenderPhase.COMPLETED -> "Completed"
    RenderPhase.FAILED -> "Failed"
    RenderPhase.CANCELLED -> "Cancelled"
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "—"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
private fun StatusCard(
    state: RenderProgress,
    outputBytes: Long,
    showOutputPath: Boolean,
    onToggleOutputPath: () -> Unit,
) {
    // Waiting animation: a pulsing label while the exporter warms up, plus the
    // spinning indicator below.
    val pulse by rememberInfiniteTransition(label = "render-wait").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "render-wait-alpha",
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.isActive) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(96.dp)) {
                        if (state.phase == RenderPhase.RUNNING) {
                            CircularProgressIndicator(
                                progress = { state.progress / 100f },
                                modifier = Modifier.size(96.dp),
                                strokeWidth = 7.dp,
                            )
                            Text(
                                "${state.progress}%",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(96.dp), strokeWidth = 7.dp)
                            Text("…", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Spacer(Modifier.width(Spacing.md))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        state.phase.label() + (state.projectName?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (state.phase == RenderPhase.FAILED) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        state.message ?: state.error ?: "Waiting…",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.isActive) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = pulse)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.isActive) {
                if (state.phase == RenderPhase.RUNNING) {
                    LinearProgressIndicator(
                        progress = { state.progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "${state.progress}% · output ${formatSize(outputBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Preparing the exporter…", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state.phase == RenderPhase.COMPLETED) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Video file ready · ${formatSize(outputBytes)}", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = onToggleOutputPath) {
                        Text(if (showOutputPath) "Hide details" else "Show details")
                    }
                }
                Text(
                    "Saved to Gallery → Movies → MovieRenderStudio (or Files → Android/data/com.movierecap.platform/files/Movies).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (showOutputPath) {
                    Text(state.outputPath.orEmpty(), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(record: RenderRecord, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("${record.projectName} · ${record.status}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${record.durationMs / 1000}s · ${record.error ?: record.outputUri?.substringAfterLast('/') ?: ""}",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            ToolButton(
                label = stringResource(R.string.action_delete),
                onClick = onDelete,
                icon = Icons.Filled.Delete,
            )
        }
    }
}

private fun shareOutput(context: android.content.Context, openableFile: String) {
    val file = File(openableFile)
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(
        context,
        context.packageName + ".fileprovider",
        file,
    )
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Share rendered video")) }
}

@Preview(name = "Render 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun RenderLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        RenderContent(
            projects = listOf(MediaProject(id = "1", name = "Trailer cut", createdAtMs = 0, updatedAtMs = 0)),
            selectedId = "1",
            state = RenderProgress(phase = RenderPhase.RUNNING, progress = 42, projectName = "Trailer cut"),
            records = listOf(
                RenderRecord(
                    id = "r1", projectName = "Trailer cut", status = "COMPLETED",
                    startedAtMs = 0, finishedAtMs = 42_000, outputUri = "file:///data/render/a.mp4",
                ),
            ),
            outputBytes = 1_800_000,
            message = null,
            showOutputPath = false,
            onToggleOutputPath = {}, onSelect = {}, onRender = {}, onCancel = {},
            onDeleteRecord = {}, onShare = {},
        )
    }
}

@Preview(name = "Render 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun RenderDarkLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) {
        RenderContent(
            projects = emptyList(),
            selectedId = null,
            state = RenderProgress(phase = RenderPhase.COMPLETED, progress = 100, projectName = "Trailer cut", outputPath = "render/Trailer_cut_1.mp4"),
            records = emptyList(),
            outputBytes = 2_400_000,
            message = null,
            showOutputPath = true,
            onToggleOutputPath = {}, onSelect = {}, onRender = {}, onCancel = {},
            onDeleteRecord = {}, onShare = {},
        )
    }
}
