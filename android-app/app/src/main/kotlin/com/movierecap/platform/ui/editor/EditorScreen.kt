package com.movierecap.platform.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.sp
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
    var project by remember(initial.id) { mutableStateOf(session.project) }
    var selectedId by remember(initial.id) { mutableStateOf<String?>(null) }
    var showClip by remember { mutableStateOf(false) }
    var showSubs by remember { mutableStateOf(false) }
    var showRatio by remember { mutableStateOf(false) }
    fun sync() { project = session.project }
    fun edit(block: () -> Unit) { block(); sync() }
    val selected = project.clips.firstOrNull { it.id == selectedId }

    fun addClips(uris: List<android.net.Uri>, voice: Boolean = false) {
        if (uris.isEmpty()) return
        edit {
            uris.forEach { uri ->
                MediaImporter.persistReadPermission(context, uri)
                val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                val clip = MediaImporter.toClip(uri, uri.lastPathSegment ?: mime ?: "Clip", mime)
                session.addClip(if (voice) clip.copy(kind = "voice") else clip)
            }
        }
        container.projectRepository.save(session.project)
    }

    val mediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addClips(it) }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) addClips(listOf(uri), voice = true) }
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

    Column(modifier = Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onExit(session.project) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("←") }
            Text(project.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1)
            SmallBtn("Render", primary = true, enabled = project.hasVisibleVideo) { onRender(session.project) }
        }

        // BIG preview player
        VideoSequencePreview(
            uris = project.clips.filter { it.enabled && it.kind == "video" }.sortedBy { it.startMs }.mapNotNull { it.uri },
            modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.dp)),
        )

        // Clear timeline strip (tap a clip to open its tools)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
            items(project.clips, key = { it.id }) { c ->
                val sel = c.id == selectedId
                val w = (((c.trimmedEndMs.coerceAtLeast(1000L)) / 1000f) * 26f).coerceIn(52f, 170f).dp
                Card(
                    Modifier.width(w).height(48.dp).clickable { selectedId = c.id; showClip = true }
                        .then(if (sel) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier),
                ) {
                    Box(
                        Modifier.fillMaxSize().background(
                            when (c.kind) {
                                "video" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                                "image" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                else -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)
                            },
                        ).padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(c.name, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                }
            }
        }

        // Compact tool bar (details in dialogs)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallBtn("+ Import") { mediaLauncher.launch(arrayOf("video/*", "audio/*", "image/*")) }
            SmallBtn("✂ Cut", enabled = selected != null) { selected?.let { s -> edit { session.splitClipAtHalf(s.id) } } }
            SmallBtn("Text") { showSubs = true }
            SmallBtn("Voice") { voiceLauncher.launch(arrayOf("audio/*")) }
            SmallBtn("Ratio") { showRatio = true }
            SmallBtn("Undo", enabled = session.canUndo) { edit { session.undo() } }
            SmallBtn("Redo", enabled = session.canRedo) { edit { session.redo() } }
        }
    }

    if (showClip && selected != null) {
        ClipToolsDialog(
            clip = selected,
            onChange = { updated -> edit { session.updateClip(selected.id) { updated } } },
            onSplit = { edit { session.splitClipAtHalf(selected.id) } },
            onDelete = { edit { session.removeClip(selected.id) }; showClip = false },
            onClose = { showClip = false },
        )
    }

    if (showSubs) {
        SubtitleEditorDialog(
            project = project,
            onEditText = { i, t -> edit { session.updateSubtitle(i, t) } },
            onShift = { i, d ->
                val c = project.subtitles[i]; val ns = (c.startMs + d).coerceAtLeast(0)
                edit { session.setSubtitles(project.subtitles.mapIndexed { j, cc -> if (j == i) cc.copy(startMs = ns, endMs = (cc.endMs + d).coerceAtLeast(ns)) else cc }) }
            },
            onDelete = { i -> edit { session.setSubtitles(project.subtitles.filterIndexed { j, _ -> j != i }) } },
            onAdd = {
                val start = project.subtitles.lastOrNull()?.endMs ?: 0L
                edit { session.setSubtitles(project.subtitles + SrtCue(project.subtitles.size + 1, start, start + 2000, "New subtitle")) }
            },
            onImport = { srtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) },
            onExport = { srtExport.launch("${project.name.ifBlank { "subtitles" }}.srt") },
            style = project.subtitleStyle,
            onStyle = { s -> edit { session.setSubtitleStyle(s) } },
            onClose = { showSubs = false },
        )
    }

    if (showRatio) {
        RatioDialog(
            width = project.width,
            height = project.height,
            onPick = { w, h -> edit { session.setVideoSize(w, h) } },
            onClose = { showRatio = false },
        )
    }
}

@Composable
private fun SmallBtn(label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    if (primary) {
        Button(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), modifier = Modifier.height(34.dp)) { Text(label, fontSize = 12.sp) }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), modifier = Modifier.height(34.dp)) { Text(label, fontSize = 12.sp) }
    }
}

@Composable
private fun ClipToolsDialog(
    clip: ProjectClip,
    onChange: (ProjectClip) -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(clip.name, maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField("Start", clip.startMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(startMs = it.coerceAtLeast(0))) } }
                    NumField("TrimIn", clip.trimInMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimInMs = it.coerceAtLeast(0))) } }
                    NumField("TrimOut", clip.trimOutMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimOutMs = it.coerceAtLeast(0))) } }
                }
                if (clip.kind == "audio" || clip.kind == "voice" || clip.kind == "sfx") {
                    Text("Volume ${(clip.volume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    Slider(value = clip.volume, onValueChange = { onChange(clip.copy(volume = it)) }, valueRange = 0f..1f)
                }
                if (clip.kind == "video" || clip.kind == "image") {
                    Text("Opacity ${(clip.opacity * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    Slider(value = clip.opacity, onValueChange = { onChange(clip.copy(opacity = it)) }, valueRange = 0.1f..1f)
                    Text("Scale ${(clip.scale * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    Slider(value = clip.scale, onValueChange = { onChange(clip.copy(scale = it)) }, valueRange = 0.1f..3f)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallBtn("✂ Split") { onSplit() }
                    SmallBtn("Del") { onDelete() }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

@Composable
private fun SubtitleEditorDialog(
    project: MediaProject,
    onEditText: (Int, String) -> Unit,
    onShift: (Int, Long) -> Unit,
    onDelete: (Int) -> Unit,
    onAdd: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    style: SubtitleStyle,
    onStyle: (SubtitleStyle) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Subtitles (${project.subtitles.size})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallBtn("+ Cue") { onAdd() }
                    SmallBtn("Import SRT") { onImport() }
                    SmallBtn("Export SRT") { onExport() }
                }
                Column(
                    Modifier.height(260.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    project.subtitles.forEachIndexed { i, cue ->
                        Card {
                            Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${SrtTime.format(cue.startMs)} → ${SrtTime.format(cue.endMs)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                OutlinedTextField(value = cue.text, onValueChange = { onEditText(i, it) }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth(), minLines = 1)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SmallBtn("−.5") { onShift(i, -500) }
                                    SmallBtn("+.5") { onShift(i, 500) }
                                    SmallBtn("−5") { onShift(i, -5000) }
                                    SmallBtn("+5") { onShift(i, 5000) }
                                    SmallBtn("Del") { onDelete(i) }
                                }
                            }
                        }
                    }
                }
                Text("Style · ${style.fontSizeSp}sp", style = MaterialTheme.typography.labelSmall)
                Slider(value = style.fontSizeSp.toFloat(), onValueChange = { onStyle(style.copy(fontSizeSp = it.toInt())) }, valueRange = 12f..64f)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("bottom" to "Bottom", "center" to "Center", "top" to "Top").forEach { (k, label) -> SmallBtn(label) { onStyle(style.copy(alignment = k)) } }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

@Composable
private fun NumField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1, fontSize = 10.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
@Composable
private fun RatioDialog(width: Int, height: Int, onPick: (Int, Int) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ratio & resolution (${width}x${height})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aspect ratio", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallBtn("16:9") { onPick(1920, 1080) }
                    SmallBtn("9:16") { onPick(1080, 1920) }
                    SmallBtn("1:1") { onPick(1080, 1080) }
                }
                Text("Resolution", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val landscape = width >= height
                    SmallBtn("720p") { onPick(if (landscape) 1280 else 720, if (landscape) 720 else 1280) }
                    SmallBtn("1080p") { onPick(if (landscape) 1920 else 1080, if (landscape) 1080 else 1920) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}
