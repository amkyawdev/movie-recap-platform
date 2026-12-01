package com.movierecap.platform.ui.tts

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import com.movierecap.platform.ui.theme.GlassCard as Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.tts.ScriptImporter
import com.movierecap.platform.tts.TtsSettings
import com.movierecap.platform.tts.TtsVoice
import com.movierecap.platform.tts.nara.NaraVoices
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Burmese text-to-speech, fully on-device with the Nara Mini v1 model:
 * pick one of the four preset voices (downloaded once), type or import an
 * SRT/TXT script, generate, then audition, save, or push the take straight into
 * the editor's most recent project.
 */
@Composable
fun TtsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = remember { container.naraTtsProvider }

    var voices by remember { mutableStateOf<List<TtsVoice>>(emptyList()) }
    var selectedVoice by rememberSaveable { mutableStateOf(NaraVoices.all.first().id) }
    var ready by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var lastAudioBytes by remember { mutableStateOf<ByteArray?>(null) }
    var lastAudioFile by remember { mutableStateOf<File?>(null) }
    var projects by remember { mutableStateOf(container.projectRepository.list()) }

    val player = remember { ExoPlayer.Builder(context).build() }
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(lastAudioFile) {
        val f = lastAudioFile ?: return@LaunchedEffect
        runCatching { player.setMediaItem(MediaItem.fromUri(Uri.fromFile(f))); player.prepare() }
    }

    LaunchedEffect(Unit) {
        voices = runCatching { provider.myanmarVoices() }.getOrDefault(emptyList())
        ready = NaraVoices.all.associate { it.id to provider.isDownloaded(it.id) }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }
                .onSuccess { raw ->
                    if (raw == null) {
                        error = "Could not read that file."
                    } else {
                        val imported = ScriptImporter.fromFileContent(raw)
                        text = imported.text
                        message = imported.message
                        error = if (imported.text.isEmpty()) "The file was empty." else null
                    }
                }
                .onFailure { error = "Could not read that file: ${it.message}" }
        }
    }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        if (uri != null && lastAudioBytes != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(lastAudioBytes) }
                message = "Audio saved"
            }.onFailure { error = it.message }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        item {
            Text("Burmese voice (offline)", style = MaterialTheme.typography.titleSmall)
            Text(
                "Nara Mini v1 runs on this device: no account, no API key, no network after the first download.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        items(voices.ifEmpty { NaraVoices.all.map { TtsVoice(it.id, it.displayName) } }, key = { it.id }) { voice ->
            val isReady = ready[voice.id] == true
            val isDownloading = downloadingId == voice.id
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedVoice == voice.id, onClick = { selectedVoice = voice.id })
                        Column(Modifier.weight(1f).padding(start = Spacing.xs)) {
                            Text(voice.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                when {
                                    isReady -> "Downloaded · ready offline"
                                    isDownloading -> "Downloading ${(downloadProgress * 100).toInt()}%"
                                    else -> "Not downloaded · ~185 MB once"
                                },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        if (!isReady && !isDownloading) {
                            ToolButton("Download", onClick = {
                                error = null
                                scope.launch {
                                    downloadingId = voice.id
                                    downloadProgress = 0f
                                    runCatching { provider.download(voice.id) { downloadProgress = it } }
                                        .onSuccess { ok ->
                                            ready = ready + (voice.id to ok)
                                            message = if (ok) "${voice.name} is ready" else null
                                        }
                                        .onFailure { error = "Download failed: ${it.message}" }
                                    downloadingId = null
                                }
                            })
                        }
                    }
                    if (isDownloading) LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        item {
            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Import SRT or TXT")
            }
        }
        item {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Text to speak (Myanmar)") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { provider.synthesize(TtsSettings(selectedVoice), text) }
                            }.onSuccess { bytes ->
                                val dir = File(context.filesDir, "tts").apply { mkdirs() }
                                val file = File(dir, "voice_${System.currentTimeMillis()}.wav")
                                runCatching { file.writeBytes(bytes) }
                                lastAudioBytes = bytes
                                lastAudioFile = file
                                message = "Generated ${bytes.size / 1024} KB"
                            }.onFailure { error = it.message }
                            busy = false
                        }
                    },
                    enabled = !busy && ready[selectedVoice] == true && text.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Generate")
                }
                if (lastAudioBytes != null) {
                    IconButton(onClick = {
                        if (playing) player.pause() else {
                            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                            player.play()
                        }
                    }) {
                        Icon(
                            imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "Pause generated audio" else "Play generated audio",
                        )
                    }
                }
            }
        }
        if (lastAudioBytes != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToolButton("Save audio…", onClick = { saveLauncher.launch("tts_${System.currentTimeMillis()}.wav") })
                    ToolButton(
                        label = if (projects.isEmpty()) "Add to project" else "Add to editing",
                        onClick = {
                            if (projects.isEmpty()) {
                                message = "No projects yet — create one in the Editor first."
                            } else {
                                val target = projects.first()
                                val clip = ProjectClip(
                                    id = UUID.randomUUID().toString(),
                                    name = "Nara voice",
                                    kind = "voice",
                                    uri = lastAudioFile?.toURI()?.toString(),
                                )
                                container.projectRepository.load(target.id)?.let { loaded ->
                                    container.projectRepository.save(loaded.copy(clips = loaded.clips + clip))
                                    projects = container.projectRepository.list()
                                    message = "Added to '${target.name}' — open the Editor to mix it"
                                }
                            }
                        },
                    )
                }
            }
        }
        if (error != null) item { Text(error!!, color = MaterialTheme.colorScheme.error) }
        if (message != null) item { Text(message!!, style = MaterialTheme.typography.bodySmall) }
    }
}

@Preview(name = "TTS Nara 360x640 dark", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun TtsPreview() {
    MovieRecapTheme(darkTheme = true) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text("Burmese voice (offline)", style = MaterialTheme.typography.titleSmall)
            Text("မြူနှင်းနွယ် · Downloaded · ready offline")
            Text("ကျူးလွန်းသီ · Not downloaded · ~185 MB once")
        }
    }
}
