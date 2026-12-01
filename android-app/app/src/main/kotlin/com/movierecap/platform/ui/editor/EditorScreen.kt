package com.movierecap.platform.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.movierecap.platform.R
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.EditSession
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.editor.project.SubtitleStyle
import com.movierecap.platform.editor.srt.SrtCue
import com.movierecap.platform.editor.srt.SrtParser
import com.movierecap.platform.editor.srt.SrtTime
import com.movierecap.platform.media.import.MediaImporter
import com.movierecap.platform.ui.theme.IconToolButton
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.TimeShiftStepper
import com.movierecap.platform.ui.theme.ToolButton
import java.util.UUID

@Composable
fun EditorScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onRender: (String) -> Unit,
    initialProjectId: String? = null,
    newProjectRequest: Boolean = false,
    onRequestHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var activeProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var projects by remember { mutableStateOf(container.projectRepository.list()) }
    var message by remember { mutableStateOf<String?>(null) }

    // Only the id is saved; the project itself is re-read from the repository so
    // rotation/process death cannot restore a stale copy.
    val activeProject = activeProjectId?.let { id -> projects.firstOrNull { it.id == id } }

    fun createProject() {
        val project = MediaProject(
            id = UUID.randomUUID().toString(),
            name = "Untitled ${projects.size + 1}",
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
        )
        container.projectRepository.save(project)
        projects = container.projectRepository.list()
        activeProjectId = project.id
        editing = true
    }

    // Dashboard handoff: open a specific project, or start a fresh one.
    LaunchedEffect(initialProjectId, newProjectRequest) {
        when {
            newProjectRequest -> {
                createProject()
                onRequestHandled()
            }
            initialProjectId != null -> {
                activeProjectId = initialProjectId
                editing = true
                onRequestHandled()
            }
        }
    }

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
            initial = activeProject,
            onExit = { finalProject ->
                container.projectRepository.save(finalProject)
                projects = container.projectRepository.list()
                activeProjectId = null
                editing = false
            },
            onRender = { p -> container.projectRepository.save(p); onRender(p.id) },
        )
        else -> ProjectListScreen(
            projects = projects,
            message = message,
            onCreate = { createProject() },
            onOpen = { activeProjectId = it.id; editing = true },
            onDelete = { container.projectRepository.delete(it.id); projects = container.projectRepository.list() },
            onImportJson = { importProjectLauncher.launch(arrayOf("*/*")) },
        )
    }
}

@Composable
private fun ProjectListScreen(
    projects: List<MediaProject>,
    message: String?,
    onCreate: () -> Unit,
    onOpen: (MediaProject) -> Unit,
    onDelete: (MediaProject) -> Unit,
    onImportJson: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToolButton("New project", onClick = onCreate, icon = Icons.Filled.Add, primary = true)
            ToolButton("Import project", onClick = onImportJson)
        }
        if (message != null) {
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (projects.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.editor_no_projects),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(projects) { _, p ->
                ProjectCard(p, onOpen = { onOpen(p) }, onDelete = { onDelete(p) })
            }
        }
    }
}

@Composable
private fun ProjectCard(project: MediaProject, onOpen: () -> Unit, onDelete: () -> Unit) {
    androidx.compose.material3.Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${project.clips.size} clips · ${project.subtitles.size} cues · ${project.durationMs / 1000}s",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            IconToolButton(
                icon = Icons.Filled.Delete,
                contentDescription = "Delete project ${project.name}",
                onClick = onDelete,
            )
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
    var selectedId by rememberSaveable(initial.id) { mutableStateOf<String?>(null) }
    var showClip by rememberSaveable { mutableStateOf(false) }
    var showSubs by rememberSaveable { mutableStateOf(false) }
    var showRatio by rememberSaveable { mutableStateOf(false) }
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
            // Close the sheet so the imported cues are visible in the preview.
            showSubs = false
        }
    }
    val srtExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(SrtParser.toSrt(session.project.subtitles).toByteArray()) }
        }
    }

    EditorWorkContent(
        project = project,
        selectedId = selectedId,
        canUndo = session.canUndo,
        canRedo = session.canRedo,
        onBack = { onExit(session.project) },
        onRender = { onRender(session.project) },
        onSelectClip = { id -> selectedId = id; showClip = true },
        onImport = { mediaLauncher.launch(arrayOf("video/*", "audio/*", "image/*")) },
        onImportSrt = { srtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) },
        onCut = { selected?.let { s -> edit { session.splitClipAtHalf(s.id) } } },
        onSubtitles = { showSubs = true },
        onVoice = { voiceLauncher.launch(arrayOf("audio/*")) },
        onRatio = { showRatio = true },
        onUndo = { edit { session.undo() } },
        onRedo = { edit { session.redo() } },
    )

    if (showClip && selected != null) {
        ClipToolsSheet(
            clip = selected,
            onChange = { updated -> edit { session.updateClip(selected.id) { updated } } },
            onSplit = { edit { session.splitClipAtHalf(selected.id) } },
            onDelete = { edit { session.removeClip(selected.id) }; showClip = false },
            onClose = { showClip = false },
        )
    }

    if (showSubs) {
        SubtitleEditorSheet(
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorWorkContent(
    project: MediaProject,
    selectedId: String?,
    canUndo: Boolean,
    canRedo: Boolean,
    onBack: () -> Unit,
    onRender: () -> Unit,
    onSelectClip: (String) -> Unit,
    onImport: () -> Unit,
    onImportSrt: () -> Unit,
    onCut: () -> Unit,
    onSubtitles: () -> Unit,
    onVoice: () -> Unit,
    onRatio: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    val selected = project.clips.firstOrNull { it.id == selectedId }
    BoxWithConstraints(Modifier.fillMaxSize().padding(Spacing.xs)) {
        // Landscape / tablet: preview beside the tools instead of squeezing the
        // player into a thin strip above them.
        val wide = maxWidth >= 600.dp || maxWidth > maxHeight
        val maxH = maxHeight
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            EditorHeader(project, onBack = onBack, onRender = onRender)

            val playedClips = project.clips.filter { it.enabled && it.kind == "video" }.sortedBy { it.startMs }
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                VideoSequencePreview(
                    uris = playedClips.mapNotNull { it.uri },
                    modifier = modifier.clip(RoundedCornerShape(10.dp)),
                    subtitles = project.subtitles,
                    subtitleStyle = project.subtitleStyle,
                    timelineStartMs = playedClips.minOfOrNull { it.startMs } ?: 0L,
                    videoAspect = project.width.toFloat() / project.height.coerceAtLeast(1).toFloat(),
                )
            }
            val tools: @Composable (Modifier) -> Unit = { modifier ->
                Column(
                    modifier = modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    ClipTimeline(project, selectedId, onSelectClip)
                    if (project.subtitles.isNotEmpty()) {
                        Text(
                            "${project.subtitles.size} subtitle cues shown in the preview",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    EditorToolbar(
                        hasSelection = selected != null,
                        canUndo = canUndo,
                        canRedo = canRedo,
                        onImport = onImport,
                        onImportSrt = onImportSrt,
                        onCut = onCut,
                        onSubtitles = onSubtitles,
                        onVoice = onVoice,
                        onRatio = onRatio,
                        onUndo = onUndo,
                        onRedo = onRedo,
                    )
                }
            }

            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    preview(Modifier.weight(1.2f).fillMaxHeight())
                    tools(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                preview(Modifier.fillMaxWidth().weight(1f))
                tools(Modifier.fillMaxWidth().heightIn(max = maxH * 0.55f))
            }
        }
    }
}

@Composable
private fun EditorHeader(project: MediaProject, onBack: () -> Unit, onRender: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.fillMaxWidth(),
    ) {
        IconToolButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back to project list",
            onClick = onBack,
        )
        Text(
            project.name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ToolButton(stringResource(R.string.action_render), onClick = onRender, primary = true, enabled = project.hasVisibleVideo)
    }
}

@Composable
private fun ClipTimeline(project: MediaProject, selectedId: String?, onSelectClip: (String) -> Unit) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        items(project.clips, key = { it.id }) { c ->
            val sel = c.id == selectedId
            val w = (((c.trimmedEndMs.coerceAtLeast(1000L)) / 1000f) * 26f).coerceIn(52f, 170f).dp
            androidx.compose.material3.Card(
                Modifier.width(w).height(52.dp).clickable { onSelectClip(c.id) }
                    .then(if (sel) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier),
            ) {
                Box(
                    Modifier.fillMaxSize().background(
                        when (c.kind) {
                            "video" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                            "image" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)
                        },
                    ).padding(Spacing.xs),
                    contentAlignment = Alignment.Center,
                ) { Text(c.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorToolbar(
    hasSelection: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onImport: () -> Unit,
    onImportSrt: () -> Unit,
    onCut: () -> Unit,
    onSubtitles: () -> Unit,
    onVoice: () -> Unit,
    onRatio: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        ToolButton("Import", onClick = onImport, icon = Icons.Filled.Add)
        ToolButton("Import SRT", onClick = onImportSrt, icon = Icons.Filled.Upload)
        IconToolButton(Icons.Filled.ContentCut, "Split selected clip", onCut, enabled = hasSelection)
        IconToolButton(Icons.Filled.Subtitles, "Edit subtitles", onSubtitles)
        ToolButton("Voice", onClick = onVoice, icon = Icons.Filled.RecordVoiceOver)
        IconToolButton(Icons.Filled.AspectRatio, "Aspect ratio and resolution", onRatio)
        IconToolButton(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.action_undo), onUndo, enabled = canUndo)
        IconToolButton(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.action_redo), onRedo, enabled = canRedo)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipToolsSheet(
    clip: ProjectClip,
    onChange: (ProjectClip) -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        ClipToolsContent(clip, onChange, onSplit, onDelete, onClose, Modifier.imePadding())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipToolsContent(
    clip: ProjectClip,
    onChange: (ProjectClip) -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg)
            .padding(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(clip.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)

        // Three numeric fields stack on narrow phones, sit side by side when
        // there is room.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stack = maxWidth < 380.dp
            if (stack) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    NumField("Start (ms)", clip.startMs.toString(), Modifier.fillMaxWidth()) { v -> v.toLongOrNull()?.let { onChange(clip.copy(startMs = it.coerceAtLeast(0))) } }
                    NumField("Trim in (ms)", clip.trimInMs.toString(), Modifier.fillMaxWidth()) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimInMs = it.coerceAtLeast(0))) } }
                    NumField("Trim out (ms)", clip.trimOutMs.toString(), Modifier.fillMaxWidth()) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimOutMs = it.coerceAtLeast(0))) } }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    NumField("Start (ms)", clip.startMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(startMs = it.coerceAtLeast(0))) } }
                    NumField("Trim in (ms)", clip.trimInMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimInMs = it.coerceAtLeast(0))) } }
                    NumField("Trim out (ms)", clip.trimOutMs.toString(), Modifier.weight(1f)) { v -> v.toLongOrNull()?.let { onChange(clip.copy(trimOutMs = it.coerceAtLeast(0))) } }
                }
            }
        }

        if (clip.kind == "audio" || clip.kind == "voice" || clip.kind == "sfx") {
            Text("Volume ${(clip.volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(value = clip.volume, onValueChange = { onChange(clip.copy(volume = it)) }, valueRange = 0f..1f)
        }
        if (clip.kind == "video" || clip.kind == "image") {
            Text("Opacity ${(clip.opacity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(value = clip.opacity, onValueChange = { onChange(clip.copy(opacity = it)) }, valueRange = 0.1f..1f)
            Text("Scale ${(clip.scale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(value = clip.scale, onValueChange = { onChange(clip.copy(scale = it)) }, valueRange = 0.1f..3f)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToolButton("Split", onClick = onSplit, icon = Icons.Filled.ContentCut)
            ToolButton("Delete clip", onClick = onDelete, icon = Icons.Filled.Delete)
            ToolButton(stringResource(R.string.action_done), onClick = onClose, primary = true)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubtitleEditorSheet(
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
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        SubtitleEditorContent(
            project = project,
            onEditText = onEditText,
            onShift = onShift,
            onDelete = onDelete,
            onAdd = onAdd,
            onImport = onImport,
            onExport = onExport,
            style = style,
            onStyle = onStyle,
            onClose = onClose,
            modifier = Modifier.fillMaxHeight(0.92f).imePadding(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitleEditorContent(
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text("Subtitles (${project.subtitles.size})", style = MaterialTheme.typography.titleMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            ToolButton("Add cue", onClick = onAdd, icon = Icons.Filled.Add)
            ToolButton("Import SRT", onClick = onImport)
            ToolButton("Export SRT", onClick = onExport)
            ToolButton(stringResource(R.string.action_done), onClick = onClose, primary = true)
        }

        if (project.subtitles.isEmpty()) {
            Text(
                "No subtitle cues yet. Add one or import an SRT file.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            contentPadding = PaddingValues(vertical = Spacing.xs),
        ) {
            itemsIndexed(project.subtitles) { i, cue ->
                androidx.compose.material3.Card {
                    Column(
                        Modifier.padding(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${SrtTime.format(cue.startMs)} → ${SrtTime.format(cue.endMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            IconToolButton(
                                icon = Icons.Filled.Delete,
                                contentDescription = "Delete subtitle cue ${i + 1}",
                                onClick = { onDelete(i) },
                            )
                        }
                        OutlinedTextField(
                            value = cue.text,
                            onValueChange = { onEditText(i, it) },
                            label = { Text("Text") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 1,
                        )
                        TimeShiftStepper(onShift = { delta -> onShift(i, delta) })
                    }
                }
            }
        }

        Text("Size · ${style.fontSizeSp}sp", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = style.fontSizeSp.toFloat(),
            onValueChange = { onStyle(style.copy(fontSizeSp = it.toInt())) },
            valueRange = 12f..64f,
        )

        Text("Colour", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            listOf(
                0xFFFFFFFF, // white
                0xFFFFEB3B, // yellow
                0xFF80DEEA, // cyan
                0xFF00E676, // green
                0xFFFF6B8B, // red
                0xFF000000, // black
            ).forEach { argb ->
                ColourSwatch(argb = argb, selected = style.colorArgb == argb) {
                    onStyle(style.copy(colorArgb = argb))
                }
            }
        }

        Text("Background box", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            ToolButton("None", onClick = { onStyle(style.copy(overlayArgb = 0L)) }, primary = style.overlayArgb == 0L)
            ToolButton("Dark 60%", onClick = { onStyle(style.copy(overlayArgb = 0x99000000)) }, primary = style.overlayArgb == 0x99000000)
            ToolButton("Dark 85%", onClick = { onStyle(style.copy(overlayArgb = 0xD9000000)) }, primary = style.overlayArgb == 0xD9000000)
            ToolButton("Light 70%", onClick = { onStyle(style.copy(overlayArgb = 0xB3FFFFFF)) }, primary = style.overlayArgb == 0xB3FFFFFF)
        }

        Text("Font", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            listOf("default" to "Default", "serif" to "Serif", "monospace" to "Mono", "condensed" to "Condensed").forEach { (k, label) ->
                ToolButton(label, onClick = { onStyle(style.copy(fontFamily = k)) }, primary = style.fontFamily == k)
            }
        }

        Text("Position", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            listOf("top" to "Top", "center" to "Center", "bottom" to "Bottom").forEach { (k, label) ->
                ToolButton(label, onClick = { onStyle(style.copy(alignment = k)) }, primary = style.alignment == k)
            }
        }
        Text("Move", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            ToolButton("←", onClick = { onStyle(style.copy(posX = (style.posX - 0.05f).coerceIn(-1f, 1f))) })
            ToolButton("→", onClick = { onStyle(style.copy(posX = (style.posX + 0.05f).coerceIn(-1f, 1f))) })
            ToolButton("↑", onClick = { onStyle(style.copy(posY = (style.posY - 0.05f).coerceIn(-1f, 1f))) })
            ToolButton("↓", onClick = { onStyle(style.copy(posY = (style.posY + 0.05f).coerceIn(-1f, 1f))) })
            ToolButton("Reset", onClick = { onStyle(style.copy(posX = 0f, posY = 0f)) })
        }
    }
}

@Composable
private fun ColourSwatch(argb: Long, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color(argb))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = CircleShape,
            )
            .clickable(onClick = onClick),
    )
}

@Composable
private fun NumField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RatioDialog(width: Int, height: Int, onPick: (Int, Int) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ratio & resolution (${width}x$height)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("Aspect ratio", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    ToolButton("16:9", onClick = { onPick(1920, 1080) })
                    ToolButton("9:16", onClick = { onPick(1080, 1920) })
                    ToolButton("1:1", onClick = { onPick(1080, 1080) })
                }
                Text("Resolution", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    val landscape = width >= height
                    ToolButton("720p", onClick = { onPick(if (landscape) 1280 else 720, if (landscape) 720 else 1280) })
                    ToolButton("1080p", onClick = { onPick(if (landscape) 1920 else 1080, if (landscape) 1080 else 1920) })
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

@Preview(name = "Editor work 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun EditorWorkLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        EditorWorkContent(
            project = sampleProject(), selectedId = "c1", canUndo = true, canRedo = false,
            onBack = {}, onRender = {}, onSelectClip = {}, onImport = {}, onImportSrt = {}, onCut = {},
            onSubtitles = {}, onVoice = {}, onRatio = {}, onUndo = {}, onRedo = {},
        )
    }
}

@Preview(name = "Editor work 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun EditorWorkDarkLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) {
        EditorWorkContent(
            project = sampleProject(), selectedId = null, canUndo = false, canRedo = false,
            onBack = {}, onRender = {}, onSelectClip = {}, onImport = {}, onImportSrt = {}, onCut = {},
            onSubtitles = {}, onVoice = {}, onRatio = {}, onUndo = {}, onRedo = {},
        )
    }
}

@Preview(name = "Editor landscape 891x411 dark", widthDp = 891, heightDp = 411, showBackground = true)
@Composable
private fun EditorLandscapePreview() {
    MovieRecapTheme(darkTheme = true) {
        EditorWorkContent(
            project = sampleProject(), selectedId = "c1", canUndo = true, canRedo = true,
            onBack = {}, onRender = {}, onSelectClip = {}, onImport = {}, onImportSrt = {}, onCut = {},
            onSubtitles = {}, onVoice = {}, onRatio = {}, onUndo = {}, onRedo = {},
        )
    }
}

@Preview(name = "Clip tools sheet 360x640", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun ClipToolsPreview() {
    MovieRecapTheme(darkTheme = true) {
        androidx.compose.material3.Surface {
            ClipToolsContent(
                clip = ProjectClip(id = "c1", name = "clip-01.mp4", kind = "video"),
                onChange = {}, onSplit = {}, onDelete = {}, onClose = {},
            )
        }
    }
}

@Preview(name = "Subtitle editor 360x640 fontScale 1.5", widthDp = 360, heightDp = 640, fontScale = 1.5f, showBackground = true)
@Composable
private fun SubtitleEditorPreview() {
    MovieRecapTheme(darkTheme = true) {
        androidx.compose.material3.Surface {
            SubtitleEditorContent(
                project = sampleProject(),
                onEditText = { _, _ -> }, onShift = { _, _ -> }, onDelete = {}, onAdd = {},
                onImport = {}, onExport = {}, style = SubtitleStyle(), onStyle = {}, onClose = {},
                modifier = Modifier.height(640.dp),
            )
        }
    }
}

private fun sampleProject(): MediaProject = MediaProject(
    id = "p1",
    name = "Trailer cut",
    createdAtMs = 0,
    updatedAtMs = 0,
    clips = listOf(
        ProjectClip(id = "c1", name = "opening.mp4", kind = "video"),
        ProjectClip(id = "c2", name = "voice.wav", kind = "voice"),
    ),
    subtitles = listOf(SrtCue(1, 0, 2000, "မင်္ဂလာပါ")),
)
