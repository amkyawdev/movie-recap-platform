package com.movierecap.platform.ui.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.VideoLibrary
import com.movierecap.platform.ui.theme.GlassCard as Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.movierecap.platform.R
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.render.RenderRecord
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import com.movierecap.platform.ui.theme.EmptyState
import java.util.Locale

/** Compact, human-readable "time since" label for the history lists. */
internal fun formatAgo(nowMs: Long, thenMs: Long): String {
    val diff = (nowMs - thenMs).coerceAtLeast(0)
    return when {
        diff < 60_000 -> "just now"
        diff < 3_600_000 -> "${diff / 60_000} min ago"
        diff < 86_400_000 -> "${diff / 3_600_000} h ago"
        else -> "${diff / 86_400_000} d ago"
    }
}

internal fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) String.format(Locale.US, "%d:%02d", minutes, seconds) else "${seconds}s"
}

/**
 * Dashboard: the shell's landing tab. Shows the editing history (projects in
 * last-edited order, taken from `MediaProject.updatedAtMs`) and the local
 * render history, plus one-tap actions to start or resume work.
 */
@Composable
fun DashboardScreen(
    container: AppContainer,
    onOpenProject: (String) -> Unit,
    onNewProject: () -> Unit,
    onOpenTts: () -> Unit,
    onOpenRender: () -> Unit,
    onOpenResources: () -> Unit,
) {
    var projects by remember { mutableStateOf(container.projectRepository.list()) }
    var renders by remember { mutableStateOf(container.renderController.history.records) }

    // Re-read when the tab is shown again so new edits/renders appear.
    LaunchedEffect(Unit) {
        projects = container.projectRepository.list()
        renders = container.renderController.history.records
    }

    DashboardContent(
        projects = projects,
        renders = renders,
        nowMs = System.currentTimeMillis(),
        onOpenProject = onOpenProject,
        onNewProject = onNewProject,
        onOpenTts = onOpenTts,
        onOpenRender = onOpenRender,
        onOpenResources = onOpenResources,
    )
}

@Composable
fun DashboardContent(
    projects: List<MediaProject>,
    renders: List<RenderRecord>,
    nowMs: Long,
    onOpenProject: (String) -> Unit,
    onNewProject: () -> Unit,
    onOpenTts: () -> Unit,
    onOpenRender: () -> Unit,
    onOpenResources: () -> Unit,
) {
    val recentProjects = projects.take(5)
    val recentRenders = renders.take(3)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                StatCard("Projects", projects.size.toString(), Modifier.weight(1f))
                StatCard("Renders", renders.size.toString(), Modifier.weight(1f))
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                ToolButton("New project", onClick = onNewProject, icon = Icons.Filled.Add, primary = true)
                ToolButton("TTS", onClick = onOpenTts, icon = Icons.Filled.RecordVoiceOver)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                ToolButton("Render", onClick = onOpenRender, icon = Icons.Filled.VideoLibrary)
                ToolButton("Resources", onClick = onOpenResources, icon = Icons.Filled.Download)
            }
        }

        item {
            Text(
                "Editing history",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
        if (recentProjects.isEmpty()) {
            item {
                EmptyState(
                    text = "No projects yet. Start a new one to begin editing.",
                    actionLabel = "New project",
                    onAction = onNewProject,
                )
            }
        }
        items(recentProjects, key = { it.id }) { project ->
            HistoryCard(
                title = project.name,
                subtitle = "${project.clips.size} clips · ${project.subtitles.size} cues · ${formatDuration(project.durationMs)}",
                meta = "Edited ${formatAgo(nowMs, project.updatedAtMs)}",
                onClick = { onOpenProject(project.id) },
            )
        }

        item {
            Text(
                "Recent renders",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
        if (recentRenders.isEmpty()) {
            item {
                Text(
                    "Nothing rendered yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(recentRenders, key = { it.id }) { record ->
            HistoryCard(
                title = record.projectName,
                subtitle = record.status.lowercase().replaceFirstChar { it.uppercase() },
                meta = "Started ${formatAgo(nowMs, record.startedAtMs)}",
                onClick = onOpenRender,
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun HistoryCard(title: String, subtitle: String, meta: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall)
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun sampleProject(id: String, name: String, minutesAgo: Long): MediaProject = MediaProject(
    id = id,
    name = name,
    createdAtMs = 0,
    updatedAtMs = System.currentTimeMillis() - minutesAgo * 60_000,
)

@Preview(name = "Dashboard 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun DashboardLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        DashboardContent(
            projects = listOf(
                sampleProject("1", "Trailer cut", 12),
                sampleProject("2", "Episode 04 recap", 180),
            ),
            renders = listOf(
                RenderRecord(
                    id = "r1", projectName = "Trailer cut", status = "COMPLETED",
                    startedAtMs = System.currentTimeMillis() - 5 * 60_000,
                    finishedAtMs = System.currentTimeMillis() - 4 * 60_000,
                ),
            ),
            nowMs = System.currentTimeMillis(),
            onOpenProject = {}, onNewProject = {}, onOpenTts = {},
            onOpenRender = {}, onOpenResources = {},
        )
    }
}

@Preview(name = "Dashboard 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun DashboardDarkLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) {
        DashboardContent(
            projects = emptyList(),
            renders = emptyList(),
            nowMs = System.currentTimeMillis(),
            onOpenProject = {}, onNewProject = {}, onOpenTts = {},
            onOpenRender = {}, onOpenResources = {},
        )
    }
}
