package com.movierecap.platform.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.EditSession
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.editor.project.SubtitleStyle
import com.movierecap.platform.editor.srt.SrtCue
import com.movierecap.platform.editor.srt.SrtParser
import com.movierecap.platform.editor.srt.SrtTime
import com.movierecap.platform.media.import.MediaImporter
import java.util.UUID

@Composable
fun EditorScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onRender: (String) -> Unit,
) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    var activeProject by remember { mutableStateOf<MediaProject?>(null) }
    var projects by remember { mutableStateOf(container.projectRepository.list()) }
    var message by remember { mutableStateOf<String?>(null) }

    val importProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@rememberLauncherForActivityResult
            val parsed = EditSession.deserialize(text)
            container.projectRepository.save(parsed)
            projects = container.projectRepository.list()
            message = "Imported '${parsed.name}'"
        }.onFailure { message = "Import failed: ${it.message}" }
    }

    when {
        editing && activeProject != null -> EditorWorkScreen(
            container = container,
            initial = activeProject!!,
            onExit = { finalProject ->
                container.projectRepository.save(finalProject)
                projects = container.projectRepository.list()
                activeProject = null
                editing = false
            },
            onRender = { p -> container.projectRepository.save(p); onRender(p.id) },
        )
        else -> ProjectListScreen(
            projects = projects,
            message = message,
            onBack = onBack,
            onCreate = {
                val project = MediaProject(
                    id = UUID.randomUUID().toString(),
                    name = "Untitled ${projects.size + 1}",
                    createdAtMs = System.currentTimeMillis(),
                    updatedAtMs = System.currentTimeMillis(),
                )
                container.projectRepository.save(project)
                projects = container.projectRepository.list()
                activeProject = project
                editing = true
            },
            onOpen = { activeProject = it; editing = true },
            onDelete = { container.projectRepository.delete(it.id); projects = container.projectRepository.list() },
            onImportJson = { importProjectLauncher.launch(arrayOf("*/*")) },
        )
    }
}

@Composable
private fun ProjectListScreen(
    projects: List<MediaProject>,
    message: String?,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (MediaProject) -> Unit,
    onDelete: (MediaProject) -> Unit,
    onImportJson: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack) { Text("←") }
            Text("Movie Editor", style = MaterialTheme.typography.titleLarge)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCreate) { Text("New project") }
            OutlinedButton(onClick = onImportJson) { Text("Import project") }
        }
        if (message != null) Text(message.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (projects.isEmpty()) item { Text("No projects yet. Tap New project.", style = MaterialTheme.typography.bodySmall) }
            itemsIndexed(projects) { _, p ->
                Card(Modifier.fillMaxWidth().clickable { onOpen(p) }) {
                    Row(Modifier.padding(10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            Text("${p.clips.size} clips · ${p.subtitles.size} cues · ${p.durationMs / 1000}s", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(onClick = { onDelete(p) }) { Text("Del") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorWorkScreen(
    container: AppContainer,
    initial: MediaProject,
    onExit: (MediaProject) -> Unit,
    onRender: (MediaProject) -> Unit,
) {
    val context = LocalContext.current
    val session = remember(initial.id) { EditSession(initial) }
    // CRITICAL: observable project snapshot so the UI recomposes after every edit.
    var project by remember(initial.id) { mutableStateOf(session.project) }
    fun sync() { project = session.project }
    fun edit(block: () -> Unit) { block(); sync() }

    val mediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        edit {
            uris.forEach { uri ->
                MediaImporter.persistReadPermission(context, uri)
                val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                session.addClip(MediaImporter.toClip(uri, uri.lastPathSegment ?: mime ?: "Clip", mime))
            }
        }
        container.projectRepository.save(session.project)
    }
    val srtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return@runCatching
            edit { session.setSubtitles(SrtParser.parse(text).cues) }
            container.projectRepository.save(session.project)
        }
    }
    val srtExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(SrtParser.toSrt(session.project.subtitles).toByteArray()) }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onExit(session.project) }) { Text("← Save") }
            Button(onClick = { onRender(session.project) }, enabled = project.hasVisibleVideo) { Text("Render →") }
        }

        VideoSequencePreview(
            uris = project.clips.filter { it.enabled && it.kind == "video" }.sortedBy { it.startMs }.mapNotNull { it.uri },
            modifier = Modifier.clip(RoundedCornerShape(8.dp)),
        )

        // Proportional visual timeline.
        if (project.clips.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(6.dp))) {
                project.clips.forEach { c ->
                    val color = when (c.kind) {
                        "video" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        "image" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        else -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    }
                    Box(Modifier.weight(c.trimmedEndMs.coerceAtLeast(1L).toFloat()).fillMaxHeight().padding(horizontal = 1.dp).background(color))
                }
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { mediaLauncher.launch(arrayOf("video/*", "audio/*", "image/*")) }) { Text("+ Import") }
            OutlinedButton(onClick = { srtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) }) { Text("SRT") }
            OutlinedButton(onClick = { srtExport.launch("${project.name.ifBlank { "subtitles" }}.srt") }) { Text("Export SRT") }
            OutlinedButton(onClick = { edit { session.undo() } }, enabled = session.canUndo) { Text("Undo") }
            OutlinedButton(onClick = { edit { session.redo() } }, enabled = session.canRedo) { Text("Redo") }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            item { Text("Clips (${project.clips.size})", style = MaterialTheme.typography.titleSmall) }
            if (project.clips.isEmpty()) item { Text("Tap + Import to add a video, audio or image.", style = MaterialTheme.typography.bodySmall) }
            itemsIndexed(project.clips) { idx, clip ->
                ClipCard(
                    clip = clip,
                    canMoveLeft = idx > 0,
                    canMoveRight = idx < project.clips.size - 1,
                    onChange = { updated -> edit { session.updateClip(clip.id) { updated } } },
                    onMove = { by -> edit { session.reorderClip(clip.id, by) } },
                    onDelete = { edit { session.removeClip(clip.id) } },
                )
            }
            item { Text("Subtitles (${project.subtitles.size})", style = MaterialTheme.typography.titleSmall) }
            if (project.subtitles.isEmpty()) item { Text("Import an SRT or edit cues below.", style = MaterialTheme.typography.bodySmall) }
            itemsIndexed(project.subtitles) { idx, cue ->
                SubtitleCard(
                    cue = cue,
                    onText = { t -> edit { session.updateSubtitle(idx, t) } },
                    onShift = { d ->
                        val ns = (cue.startMs + d).coerceAtLeast(0)
                        edit { session.setSubtitles(project.subtitles.mapIndexed { i, c -> if (i == idx) c.copy(startMs = ns, endMs = (c.endMs + d).coerceAtLeast(ns)) else c }) }
                    },
                    onDelete = { edit { session.setSubtitles(project.subtitles.filterIndexed { i, _ -> i != idx }) } },
                )
            }
            item { SubtitleStyleCard(style = project.subtitleStyle, onStyle = { s -> edit { session.setSubtitleStyle(s) } }) }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun ClipCard(
    clip: ProjectClip,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onChange: (ProjectClip) -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clip.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(clip.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberField("Start ms", clip.startMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(startMs = it.coerceAtLeast(0))) } }
                NumberField("Trim in", clip.trimInMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimInMs = it.coerceAtLeast(0))) } }
                NumberField("Trim out", clip.trimOutMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimOutMs = it.coerceAtLeast(0))) } }
            }
            if (clip.kind == "audio" || clip.kind == "voice" || clip.kind == "sfx") {
                Text("Volume ${(clip.volume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(value = clip.volume, onValueChange = { onChange(clip.copy(volume = it)) }, valueRange = 0f..1f)
            }
            if (clip.kind == "video" || clip.kind == "image") {
                Text("Opacity ${(clip.opacity * 100).toInt()}% · Scale ${(clip.scale * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(value = clip.opacity, onValueChange = { onChange(clip.copy(opacity = it)) }, valueRange = 0.1f..1f)
                Slider(value = clip.scale, onValueChange = { onChange(clip.copy(scale = it)) }, valueRange = 0.1f..3f)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { onChange(clip.copy(enabled = !clip.enabled)) }) { Text(if (clip.enabled) "On" else "Off") }
                OutlinedButton(onClick = { onMove(-1) }, enabled = canMoveLeft) { Text("←") }
                OutlinedButton(onClick = { onMove(1) }, enabled = canMoveRight) { Text("→") }
                OutlinedButton(onClick = onDelete) { Text("Del") }
            }
        }
    }
}

@Composable
private fun SubtitleCard(cue: SrtCue, onText: (String) -> Unit, onShift: (Long) -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Cue ${cue.index} · ${SrtTime.format(cue.startMs)} → ${SrtTime.format(cue.endMs)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(value = cue.text, onValueChange = onText, label = { Text("Text") }, modifier = Modifier.fillMaxWidth(), minLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { onShift(-500) }) { Text("−.5s") }
                OutlinedButton(onClick = { onShift(500) }) { Text("+.5s") }
                OutlinedButton(onClick = { onShift(-5000) }) { Text("−5s") }
                OutlinedButton(onClick = { onShift(5000) }) { Text("+5s") }
                OutlinedButton(onClick = onDelete) { Text("Del") }
            }
        }
    }
}

@Composable
private fun SubtitleStyleCard(style: SubtitleStyle, onStyle: (SubtitleStyle) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Subtitle style · ${style.fontSizeSp}sp", style = MaterialTheme.typography.titleSmall)
        Slider(value = style.fontSizeSp.toFloat(), onValueChange = { onStyle(style.copy(fontSizeSp = it.toInt())) }, valueRange = 12f..64f)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("bottom" to "Bottom", "center" to "Center", "top" to "Top").forEach { (k, label) ->
                Button(onClick = { onStyle(style.copy(alignment = k)) }) { Text(label) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0xFFFFFFFFL to "White", 0xFFFFF176L to "Yellow", 0xFFFF5252L to "Red").forEach { (argb, label) ->
                OutlinedButton(onClick = { onStyle(style.copy(colorArgb = argb)) }) { Text(label) }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}