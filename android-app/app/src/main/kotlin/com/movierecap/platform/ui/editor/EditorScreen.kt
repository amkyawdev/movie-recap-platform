package com.movierecap.platform.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.EditSession
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.editor.srt.SrtCue
import com.movierecap.platform.editor.srt.SrtParser
import com.movierecap.platform.editor.srt.SrtTime
import com.movierecap.platform.media.import.MediaImporter
import java.util.UUID

/**
 * Local movie editor. A functional foundation (not mock UI):
 *  - SAF media import (video/audio/image)
 *  - SRT import / edit / export with style controls
 *  - timeline clip controls (start, trim, volume, opacity, scale, enable)
 *  - undo/redo and JSON project persistence on-device
 */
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

    // Functional project import: reads a previously exported .mp JSON.
    val importProjectLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = context.contentResolver.openInputStream(uri)
                ?.bufferedReader()?.use { it.readText() }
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
            onRender = { activeProject!!.let { container.projectRepository.save(it); onRender(it.id) } },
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
            onOpen = {
                activeProject = it
                editing = true
            },
            onDelete = {
                container.projectRepository.delete(it.id)
                projects = container.projectRepository.list()
            },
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
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(onClick = onBack) { Text("← Back") }
        Text("Movie Editor", style = MaterialTheme.typography.headlineMedium)
        Text("Projects live on this device; import media and export MP4 locally.", style = MaterialTheme.typography.bodyMedium)
        if (message != null) Text(message.orEmpty(), color = MaterialTheme.colorScheme.error)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onCreate) { Text("New project") }
            OutlinedButton(onClick = onImportJson) { Text("Import project") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (projects.isEmpty()) {
                item { Text("No projects yet. Create one and import clips.", style = MaterialTheme.typography.bodySmall) }
            }
            itemsIndexed(projects) { _, p ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${p.clips.size} clips · ${p.subtitles.size} cues · ${p.durationMs / 1000}s",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Button(onClick = { onOpen(p) }) { Text("Open") }
                        OutlinedButton(onClick = { onDelete(p) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorWorkScreen(
    container: AppContainer,
    initial: MediaProject,
    onExit: (MediaProject) -> Unit,
    onRender: (String) -> Unit,
) {
    val context = LocalContext.current
    val session = remember(initial.id) { EditSession(initial) }
    var previewUri by remember { mutableStateOf<String?>(null) }

    val mediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        uris.forEach { uri ->
            MediaImporter.persistReadPermission(context, uri)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            val name = uri.lastPathSegment ?: mime ?: "Clip"
            session.addClip(MediaImporter.toClip(uri, name, mime))
        }
        if (uris.isNotEmpty()) container.projectRepository.save(session.project)
    }

    val srtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return@runCatching
                val parsed = SrtParser.parse(text)
                session.setSubtitles(parsed.cues)
                container.projectRepository.save(session.project)
            }
        }
    }

    val srtExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(SrtParser.toSrt(session.project.subtitles).toByteArray())
                }
            }
        }
    }

    LaunchedEffect(session.project.clips) {
        if (previewUri == null) previewUri = session.project.clips.firstOrNull { it.kind == "video" }?.uri
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onExit(session.project) }) { Text("← Save") }
            Button(onClick = { onRender(initial.id) }, enabled = session.project.hasVisibleVideo) {
                Text("Render →")
            }
        }
        VideoSequencePreview(
            uris = session.project.clips.filter { it.enabled && it.kind == "video" }
                .sortedBy { it.startMs }.mapNotNull { it.uri },
            modifier = Modifier.clip(RoundedCornerShape(8.dp)),
        )
        // Proportional visual timeline (widths by clip duration).
        if (session.project.clips.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(6.dp))) {
                session.project.clips.forEach { c ->
                    val color = when (c.kind) {
                        "video" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        "image" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        else -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    }
                    Box(
                        Modifier.weight(c.trimmedEndMs.coerceAtLeast(1L).toFloat()).fillMaxHeight()
                            .padding(horizontal = 1.dp)
                            .background(color),
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { mediaLauncher.launch(arrayOf("video/*", "audio/*", "image/*")) }) { Text("+ Import media") }
            OutlinedButton(onClick = { srtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) }) { Text("Import SRT") }
            OutlinedButton(onClick = { srtExport.launch("${session.project.name.ifBlank { "subtitles" }}.srt") }) { Text("Export SRT") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { session.undo() }, enabled = session.canUndo) { Text("Undo") }
            OutlinedButton(onClick = { session.redo() }, enabled = session.canRedo) { Text("Redo") }
            Text(
                "${session.project.clips.size} clips · ${session.project.subtitles.size} cues",
                style = MaterialTheme.typography.labelMedium,
            )
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
            item { Text("Timeline clips", style = MaterialTheme.typography.titleMedium) }
            if (session.project.clips.isEmpty()) {
                item { Text("Import a video, audio clip, image or TTS voice to begin.", style = MaterialTheme.typography.bodySmall) }
            }
            itemsIndexed(session.project.clips) { idx, clip ->
                ClipCard(
                    clip = clip,
                    canMoveLeft = idx > 0,
                    canMoveRight = idx < session.project.clips.size - 1,
                    onChange = { updated -> session.updateClip(clip.id) { updated } },
                    onMove = { by -> session.reorderClip(clip.id, by) },
                    onDelete = { session.removeClip(clip.id) },
                )
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text("Subtitles", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
            }
            if (session.project.subtitles.isEmpty()) {
                item { Text("No subtitles yet. Import an SRT or edit cues below.", style = MaterialTheme.typography.bodySmall) }
            }
            itemsIndexed(session.project.subtitles) { idx, cue ->
                SubtitleCard(
                    cue = cue,
                    onText = { session.updateSubtitle(idx, it) },
                    onShift = { deltaMs ->
                        val newStart = (cue.startMs + deltaMs).coerceAtLeast(0)
                        session.setSubtitles(session.project.subtitles.mapIndexed { i, c ->
                            if (i == idx) c.copy(startMs = newStart, endMs = (c.endMs + deltaMs).coerceAtLeast(newStart)) else c
                        })
                    },
                    onDelete = {
                        session.setSubtitles(session.project.subtitles.filterIndexed { i, _ -> i != idx })
                    },
                )
            }
            item { SubtitleStyleCard(session) }
            item { Spacer(Modifier.height(24.dp)) }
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
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(clip.name, style = MaterialTheme.typography.titleSmall)
                Text(clip.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            NumberField("Start (ms)", clip.startMs.toString()) { v ->
                v.toLongOrNull()?.let { onChange(clip.copy(startMs = it.coerceAtLeast(0))) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Trim in (ms)", clip.trimInMs.toString()) { v ->
                    v.toLongOrNull()?.let { onChange(clip.copy(trimInMs = it.coerceAtLeast(0))) }
                }
                NumberField("Trim out (ms)", clip.trimOutMs.toString()) { v ->
                    v.toLongOrNull()?.let { onChange(clip.copy(trimOutMs = it.coerceAtLeast(0))) }
                }
            }
            if (clip.kind == "audio" || clip.kind == "voice" || clip.kind == "sfx") {
                Text("Volume ${(clip.volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = clip.volume, onValueChange = { onChange(clip.copy(volume = it)) }, valueRange = 0f..1f)
            }
            if (clip.kind == "video" || clip.kind == "image") {
                Text("Opacity ${(clip.opacity * 100).toInt()}% · Scale ${(clip.scale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = clip.opacity, onValueChange = { onChange(clip.copy(opacity = it)) }, valueRange = 0.1f..1f)
                Slider(value = clip.scale, onValueChange = { onChange(clip.copy(scale = it)) }, valueRange = 0.1f..3f)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { onChange(clip.copy(enabled = !clip.enabled)) }) {
                    Text(if (clip.enabled) "Enabled" else "Disabled")
                }
                OutlinedButton(onClick = { onMove(-1) }, enabled = canMoveLeft) { Text("←") }
                OutlinedButton(onClick = { onMove(1) }, enabled = canMoveRight) { Text("→") }
                OutlinedButton(onClick = onDelete) { Text("Remove") }
            }
        }
    }
}

@Composable
private fun SubtitleCard(
    cue: SrtCue,
    onText: (String) -> Unit,
    onShift: (Long) -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Cue ${cue.index} · ${SrtTime.format(cue.startMs)} → ${SrtTime.format(cue.endMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            OutlinedTextField(
                value = cue.text,
                onValueChange = onText,
                label = { Text("Subtitle text") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 1,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onShift(-500) }) { Text("−0.5s") }
                OutlinedButton(onClick = { onShift(500) }) { Text("+0.5s") }
                OutlinedButton(onClick = { onShift(-5000) }) { Text("−5s") }
                OutlinedButton(onClick = { onShift(5000) }) { Text("+5s") }
                OutlinedButton(onClick = onDelete) { Text("Del") }
            }
        }
    }
}

@Composable
private fun SubtitleStyleCard(session: EditSession) {
    val style = session.project.subtitleStyle
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Subtitle style", style = MaterialTheme.typography.titleMedium)
        Text("Font size ${style.fontSizeSp} sp", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = style.fontSizeSp.toFloat(),
            onValueChange = { session.setSubtitleStyle(style.copy(fontSizeSp = it.toInt())) },
            valueRange = 12f..64f,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("bottom" to "Bottom", "center" to "Center", "top" to "Top").forEach { (k, label) ->
                Button(onClick = { session.setSubtitleStyle(style.copy(alignment = k)) }) { Text(label) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                0xFFFFFFFFL to "White",
                0xFFFFF176L to "Yellow",
                0xFFFF5252L to "Red",
                0xFF69F0AEL to "Green",
            ).forEach { (argb, label) ->
                OutlinedButton(onClick = { session.setSubtitleStyle(style.copy(colorArgb = argb)) }) { Text(label) }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}