package com.movierecap.platform.ui.tts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.tts.ScriptImporter
import com.movierecap.platform.tts.TtsSettings
import com.movierecap.platform.tts.TtsVoice
import com.movierecap.platform.tts.nara.NaraVoices
import com.movierecap.platform.ui.theme.GlassCard
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class TtsTake(
    val file: String,
    val voiceId: String,
    val voiceName: String,
    val text: String,
    val createdAtMs: Long,
    val bytes: Int,
)

private val historyJson = Json { ignoreUnknownKeys = true }
private fun historyFile(context: Context) = File(context.filesDir, "tts_history.json")
private val takeListSerializer = ListSerializer(TtsTake.serializer())

private fun loadHistory(context: Context): List<TtsTake> = runCatching {
    val f = historyFile(context)
    if (!f.isFile) emptyList() else historyJson.decodeFromString(takeListSerializer, f.readText())
}.getOrDefault(emptyList())

private fun saveHistory(context: Context, takes: List<TtsTake>) {
    runCatching { historyFile(context).writeText(historyJson.encodeToString(takeListSerializer, takes.take(8))) }
}

/** 64-bar RMS envelope of the 16-bit mono PCM inside a WAV file. */
private fun waveformOf(wav: ByteArray, bars: Int = 64): FloatArray {
    val header = 44
    if (wav.size <= header + 2) return FloatArray(bars)
    val samples = (wav.size - header) / 2
    val per = (samples / bars).coerceAtLeast(1)
    val out = FloatArray(bars)
    var peak = 0.0001f
    for (b in 0 until bars) {
        var sum = 0.0
        var n = 0
        for (i in 0 until per) {
            val idx = header + ((b * per + i) * 2)
            if (idx + 1 >= wav.size) break
            val v = (((wav[idx + 1].toInt() and 0xFF) shl 8) or (wav[idx].toInt() and 0xFF)).toShort() / 32768f
            sum += (v * v).toDouble()
            n++
        }
        out[b] = if (n > 0) kotlin.math.sqrt(sum / n).toFloat() else 0f
        if (out[b] > peak) peak = out[b]
    }
    return FloatArray(bars) { (out[it] / peak).coerceIn(0f, 1f) }
}

/**
 * Burmese text-to-speech, fully on-device (Nara Mini v1): prominent Generate,
 * a player with waveform + seek, download/share/copy, recent generations and
 * regenerate / edit-and-retry.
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
    var take by remember { mutableStateOf<TtsTake?>(null) }
    var waveform by remember { mutableStateOf(FloatArray(0)) }
    var history by remember { mutableStateOf(loadHistory(context)) }
    var projects by remember { mutableStateOf(container.projectRepository.list()) }
    var focusText by remember { mutableStateOf(false) }
    val textFocus = remember { FocusRequester() }

    val player = remember { ExoPlayer.Builder(context).build() }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(player) {
        while (true) {
            positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
            val d = runCatching { player.duration }.getOrDefault(0L)
            if (d > 0L) durationMs = d
            delay(120)
        }
    }
    LaunchedEffect(Unit) {
        voices = runCatching { provider.myanmarVoices() }.getOrDefault(emptyList())
        ready = NaraVoices.all.associate { it.id to provider.isDownloaded(it.id) }
    }
    LaunchedEffect(focusText) {
        if (focusText) {
            runCatching { textFocus.requestFocus() }
            focusText = false
        }
    }

    fun openTake(t: TtsTake, autoplay: Boolean) {
        val f = File(t.file)
        if (!f.isFile) { error = "That take is no longer on this device."; return }
        take = t
        durationMs = ((t.bytes - 44).coerceAtLeast(0) / 2L) * 1000L / 24_000L
        positionMs = 0L
        runCatching { waveform = waveformOf(f.readBytes()) }
        player.stop()
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(f)))
        player.prepare()
        if (autoplay) player.play()
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }
                .onSuccess { raw ->
                    if (raw == null) error = "Could not read that file."
                    else {
                        val imported = ScriptImporter.fromFileContent(raw)
                        text = imported.text
                        message = imported.message
                        error = if (imported.text.isEmpty()) "The file was empty." else null
                    }
                }
                .onFailure { error = "Could not read that file: ${it.message}" }
        }
    }
    val downloadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val t = take
        if (uri != null && t != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    File(t.file).inputStream().use { it.copyTo(out) }
                }
                message = "Saved ${File(t.file).name}"
            }.onFailure { error = it.message }
        }
    }

    var m4aToSave by remember { mutableStateOf<File?>(null) }
    val m4aLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mp4")) { uri ->
        val src = m4aToSave
        if (uri != null && src != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
                message = "Saved ${src.name}"
            }.onFailure { error = it.message }
        }
        m4aToSave = null
    }
    val generate: () -> Unit = {
        if (!busy) {
            busy = true
            error = null
            val voiceName = NaraVoices.byId(selectedVoice)?.displayName ?: selectedVoice
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { provider.synthesize(TtsSettings(selectedVoice), text) } }
                    .onSuccess { bytes ->
                        val dir = File(context.filesDir, "tts").apply { mkdirs() }
                        val file = File(dir, "nara_${System.currentTimeMillis()}.wav")
                        runCatching { file.writeBytes(bytes) }
                        val newTake = TtsTake(
                            file = file.absolutePath,
                            voiceId = selectedVoice,
                            voiceName = voiceName,
                            text = text,
                            createdAtMs = System.currentTimeMillis(),
                            bytes = bytes.size,
                        )
                        take = newTake
                        waveform = waveformOf(bytes)
                        history = (listOf(newTake) + history).take(8)
                        saveHistory(context, history)
                        durationMs = ((bytes.size - 44).coerceAtLeast(0) / 2L) * 1000L / 24_000L
                        positionMs = 0L
                        player.stop()
                        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                        player.prepare()
                        message = "Generated ${bytes.size / 1024} KB · $voiceName"
                    }
                    .onFailure { error = it.message }
                busy = false
            }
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
                "Nara Mini v1 runs on this device — no account, no key, no network after the first download.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        items(voices.ifEmpty { NaraVoices.all.map { TtsVoice(it.id, it.displayName) } }, key = { it.id }) { voice ->
            val isReady = ready[voice.id] == true
            val isDownloading = downloadingId == voice.id
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selectedVoice == voice.id, onClick = { selectedVoice = voice.id })
                    Column(Modifier.weight(1f).padding(start = Spacing.xs)) {
                        Text(voice.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            when {
                                isReady && provider.isBundled(voice.id) -> "Included · ready offline"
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
                                    .onSuccess { ok -> ready = ready + (voice.id to ok) }
                                    .onFailure { error = "Download failed: ${it.message}" }
                                downloadingId = null
                            }
                        })
                    }
                }
                if (isDownloading) {
                    LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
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
                modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp).focusRequester(textFocus),
            )
        }
        item {
            Button(
                onClick = generate,
                enabled = !busy && ready[selectedVoice] == true && text.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text("  Generating…")
                } else {
                    Text("Generate", style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        val current = take
        if (current != null) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("${current.voiceName} · ${current.bytes / 1024} KB", style = MaterialTheme.typography.labelMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (playing) {
                                player.pause()
                            } else {
                                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                                player.play()
                            }
                        }) {
                            Icon(
                                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playing) "Pause" else "Play",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Canvas(Modifier.weight(1f).height(40.dp)) {
                            val wf = waveform
                            if (wf.isEmpty()) return@Canvas
                            val step = size.width / wf.size
                            val playedX = if (durationMs > 0) size.width * (positionMs.toFloat() / durationMs) else 0f
                            wf.forEachIndexed { i, amp ->
                                val x = i * step + step / 2
                                val h = (amp * size.height).coerceAtLeast(2f)
                                drawLine(
                                    color = if (x <= playedX) Color(0xFFB47CFF) else Color(0x66FFFFFF),
                                    start = Offset(x, (size.height - h) / 2),
                                    end = Offset(x, (size.height + h) / 2),
                                    strokeWidth = (step * 0.55f).coerceAtLeast(1.5f),
                                )
                            }
                        }
                        Text(
                            "${fmtClock(positionMs)} / ${fmtClock(durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Slider(
                        value = positionMs.coerceIn(0L, maxOf(1L, durationMs)).toFloat(),
                        onValueChange = { player.seekTo(it.toLong()); positionMs = it.toLong() },
                        valueRange = 0f..maxOf(1L, durationMs).toFloat(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToolButton("Download WAV", onClick = { downloadLauncher.launch(File(current.file).name) })
                        ToolButton("M4A", onClick = {
                            busy = true
                            error = null
                            scope.launch {
                                runCatching { com.movierecap.platform.tts.TtsTranscoder.toM4a(context, File(current.file)) }
                                    .onSuccess { m4a ->
                                        m4aToSave = m4a
                                        m4aLauncher.launch(m4a.name)
                                        message = "M4A ready (${m4a.length() / 1024} KB)"
                                    }
                                    .onFailure { error = "M4A export failed: ${it.message}" }
                                busy = false
                            }
                        })
                        ToolButton("Share", onClick = { shareTake(context, current) })
                        ToolButton("Copy path", onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("tts audio", current.file))
                            message = "Path copied"
                        })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToolButton("Regenerate", onClick = generate, enabled = !busy)
                        ToolButton("Edit & retry", onClick = { focusText = true })
                        ToolButton(
                            label = if (projects.isEmpty()) "Add to project" else "Add to editing",
                            onClick = {
                                if (projects.isEmpty()) {
                                    message = "No projects yet — create one in the Editor first."
                                } else {
                                    val target = projects.first()
                                    val clip = ProjectClip(
                                        id = UUID.randomUUID().toString(),
                                        name = "Nara · ${current.voiceName}",
                                        kind = "voice",
                                        uri = File(current.file).toURI().toString(),
                                    )
                                    container.projectRepository.load(target.id)?.let { loaded ->
                                        container.projectRepository.save(loaded.copy(clips = loaded.clips + clip))
                                        projects = container.projectRepository.list()
                                        message = "Added to '${target.name}'"
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item { Text("Recent generations", style = MaterialTheme.typography.titleSmall) }
            items(history, key = { it.createdAtMs }) { h ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(h.voiceName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                h.text.take(60) + if (h.text.length > 60) "…" else "",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 2,
                            )
                        }
                        ToolButton("Play", onClick = { openTake(h, autoplay = true) })
                    }
                }
            }
        }

        if (error != null) item { Text(error!!, color = MaterialTheme.colorScheme.error) }
        if (message != null) item { Text(message!!, style = MaterialTheme.typography.bodySmall) }
    }
}

private fun fmtClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return String.format(java.util.Locale.US, "%d:%02d", total / 60, total % 60)
}

private fun shareTake(context: Context, take: TtsTake) {
    runCatching {
        val file = File(take.file)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Nara TTS — ${take.voiceName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share audio"))
    }
}
