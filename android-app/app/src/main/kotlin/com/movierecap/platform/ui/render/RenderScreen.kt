package com.movierecap.platform.ui.render

import android.content.Intent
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.render.RenderPhase
import com.movierecap.platform.render.RenderRecord
import java.io.File
import kotlinx.coroutines.delay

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
    var selectedId by remember { mutableStateOf(initialProjectId) }
    var projects by remember { mutableStateOf(container.projectRepository.list()) }
    var message by remember { mutableStateOf<String?>(null) }

    // Recompute every 400ms so live status / progress / output size refresh.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            tick++
            projects = container.projectRepository.list()
            delay(400)
        }
    }

    val state = controller.stateMachine.current
    val records = controller.history.records
    val selected = projects.firstOrNull { it.id == selectedId }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onBack) { Text("← Back") }
            Text("Render", style = MaterialTheme.typography.headlineMedium)
        }

        // ---- Project picker -------------------------------------------------
        Text("Select a project to render", style = MaterialTheme.typography.titleSmall)
        if (projects.isEmpty()) {
            Text("No projects yet. Build one in the Movie Editor first.", style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(projects, key = { it.id }) { p ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(10.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge)
                            Text("${p.clips.count { it.kind == "video" }} video · ${p.durationMs / 1000}s", style = MaterialTheme.typography.labelSmall)
                        }
                        Button(onClick = { selectedId = p.id }) {
                            Text(if (selectedId == p.id) "Selected" else "Select")
                        }
                    }
                }
            }
        }

        // ---- Render action + live status --------------------------------------
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    val project = selected ?: return@Button
                    val ts = System.currentTimeMillis()
                    val out = File(context.filesDir, "render/${sanitize(project.name)}_$ts.mp4").absolutePath
                    controller.render(project, out)
                },
                enabled = selected != null && !state.isActive,
            ) { Text(if (state.isActive) "Rendering…" else "Render MP4") }
            if (state.isActive) {
                OutlinedButton(onClick = { controller.cancel() }) { Text("Cancel") }
            }
        }

        StatusCard(state = state, outputBytes = outputBytes(state.outputPath))
        if (state.phase == RenderPhase.COMPLETED && state.outputPath != null) {
            OutlinedButton(onClick = { shareOutput(context, openableFile = state.outputPath!!) }) { Text("Share output") }
        }
        if (message != null) Text(message.orEmpty(), color = MaterialTheme.colorScheme.error)

        // ---- History --------------------------------------------------------
        Text("Local render history (${records.size})", style = MaterialTheme.typography.titleSmall)
        if (records.isEmpty()) {
            Text("Nothing rendered yet.", style = MaterialTheme.typography.bodySmall)
        }
        records.forEach { record ->
            HistoryRow(record = record, onDelete = { controller.removeRecord(record.id) })
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun sanitize(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_")

private fun outputBytes(path: String?): Long =
    path?.let { runCatching { File(it).length() }.getOrDefault(0L) } ?: 0L

@Composable
private fun StatusCard(state: com.movierecap.platform.render.RenderProgress, outputBytes: Long) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "${state.phase.name} · ${state.projectName ?: "idle"}",
                style = MaterialTheme.typography.titleMedium,
                color = if (state.phase == RenderPhase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Text(state.message ?: state.error ?: "Waiting…", style = MaterialTheme.typography.bodySmall)
            if (state.isActive) {
                if (state.phase == RenderPhase.RUNNING) {
                    LinearProgressIndicator(
                        progress = { state.progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Progress ${state.progress}% · output $outputBytes bytes", style = MaterialTheme.typography.labelMedium)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Preparing…", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state.phase == RenderPhase.COMPLETED) {
                Text("Output: ${state.outputPath}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun HistoryRow(record: RenderRecord, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(10.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("${record.projectName} · ${record.status}", style = MaterialTheme.typography.bodyMedium)
                Text("${record.durationMs / 1000}s · ${record.error ?: record.outputUri ?: ""}", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(onClick = onDelete) { Text("Delete") }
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