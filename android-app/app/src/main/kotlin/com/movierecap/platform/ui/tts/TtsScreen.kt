package com.movierecap.platform.ui.tts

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.movierecap.platform.core.security.KeystorePrefs
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.MediaProject
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.editor.srt.SrtParser
import com.movierecap.platform.tts.TtsSettings
import com.movierecap.platform.tts.TtsVoice
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Text-to-Speech generator. English UI with honest provider handling:
 * Myanmar speaker profiles are shown only when the selected provider actually
 * reports them (HuggingFace free MMS model, device voices for `my`, or the
 * configured ElevenLabs account); otherwise the UI says none are available.
 */
@Composable
fun TtsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val mainProviderId = remember {
        val hf = container.huggingFaceTtsProvider
        val hfConfigured = container.keystorePrefs.has(KeystorePrefs.HF_TOKEN)
        if (hfConfigured) hf.providerId else container.deviceTtsProvider.providerId
    }

    var providerId by remember { mutableStateOf(mainProviderId) }
    var voices by remember { mutableStateOf<List<TtsVoice>>(emptyList()) }
    var voiceId by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var speed by remember { mutableStateOf(1f) }
    var pitch by remember { mutableStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastAudioBytes by remember { mutableStateOf<ByteArray?>(null) }
    var lastAudioFile by remember { mutableStateOf<File?>(null) }
    var projects by remember { mutableStateOf(container.projectRepository.list()) }
    var message by remember { mutableStateOf<String?>(null) }

    val provider = remember(providerId) {
        listOf(
            container.huggingFaceTtsProvider,
            container.deviceTtsProvider,
            container.elevenLabsTtsProvider,
        ).firstOrNull { it.providerId == providerId }
    }

    // Load voices whenever the provider (or token/config) changes.
    androidx.compose.runtime.LaunchedEffect(providerId) {
        lastAudioBytes = null
        lastAudioFile = null
        voiceId = null
        voices = emptyList()
        if (provider != null) {
            runCatching { provider.myanmarVoices() }
                .onSuccess { voices = it; voiceId = it.firstOrNull()?.id }
                .onFailure { error = it.message }
        }
    }

    val srtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val t = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (t != null) text = SrtParser.parse(t).cues.joinToString("\n") { it.text }
            }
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

    val synthesize: () -> Unit = {
        val chosenVoice = voiceId
        val providerNonNull = provider
        if (providerNonNull == null) {
            error = "No TTS provider selected."
        } else if (text.isBlank()) {
            error = "Type some text first."
        } else if (chosenVoice.isNullOrBlank()) {
            error = providerNonNull.displayName + " reports no Myanmar voice. Check the provider config."
        } else {
            busy = true
            error = null
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = providerNonNull.synthesize(TtsSettings(chosenVoice, speed, pitch), text)
                        val dir = File(context.filesDir, "tts").apply { mkdirs() }
                        val file = File(dir, "voice_${System.currentTimeMillis()}.wav")
                        file.writeBytes(bytes)
                        bytes to file
                    }
                }.onSuccess { (bytes, file) ->
                    lastAudioBytes = bytes
                    lastAudioFile = file
                    message = "Generated ${bytes.size / 1024} KB → ${file.name}"
                }.onFailure { error = it.message }
                busy = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onBack) { Text("← Back") }
            Text("TTS Generator", style = MaterialTheme.typography.headlineMedium)
        }

        // Provider selection (only real, configured providers appear).
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                container.huggingFaceTtsProvider to (container.keystorePrefs.has(KeystorePrefs.HF_TOKEN)),
                container.deviceTtsProvider to true,
                container.elevenLabsTtsProvider to container.keystorePrefs.has(KeystorePrefs.ELEVENLABS_API_KEY),
            ).forEach { (p, configured) ->
                Button(
                    onClick = { providerId = p.providerId },
                    enabled = configured,
                ) {
                    Text(if (configured) p.displayName else "${p.displayName}\n(needs key)")
                }
            }
        }

        if (!container.keystorePrefs.has(KeystorePrefs.HF_TOKEN)) {
            Text(
                "Hugging Face free TTS needs a token → Settings → Hugging Face. Set it to use facebook/mms-tts-mya (free Burmese TTS).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        // Myanmar speaker profiles — only what the provider really reports.
        Text("Myanmar speaker profiles", style = MaterialTheme.typography.titleSmall)
        if (voices.isEmpty()) {
            Text(
                "No Myanmar voices from " + (provider?.displayName ?: "provider") +
                    ". This provider/account has no Burmese voice configured.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        } else {
            voices.forEach { v ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(v.name, style = MaterialTheme.typography.bodyLarge)
                            Text("id: ${v.id}", style = MaterialTheme.typography.labelSmall)
                        }
                        Button(onClick = { voiceId = v.id }) { Text(if (voiceId == v.id) "Selected" else "Select") }
                    }
                }
            }
        }

        if (provider?.supportsSpeed == true || provider?.supportsPitch == true) {
            Text("Voice settings", style = MaterialTheme.typography.titleSmall)
            if (provider?.supportsSpeed == true) {
                Text("Speed ${String.format("%.2f", speed)}", style = MaterialTheme.typography.labelMedium)
                Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.5f..2f)
            }
            if (provider?.supportsPitch == true) {
                Text("Pitch ${String.format("%.2f", pitch)}", style = MaterialTheme.typography.labelMedium)
                Slider(value = pitch, onValueChange = { pitch = it }, valueRange = 0.5f..2f)
            }
        }

        OutlinedButton(onClick = { srtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("Import SRT (loads cue texts into the box below)")
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Text to speak") },
            modifier = Modifier.fillMaxWidth().height(140.dp),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = synthesize, enabled = !busy) { Text("Generate") }
            if (busy) CircularProgressIndicator(modifier = Modifier.height(24.dp))
        }

        if (lastAudioBytes != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { saveLauncher.launch("tts_${System.currentTimeMillis()}.wav") }) { Text("Save audio…") }
                OutlinedButton(onClick = {
                    if (projects.isEmpty()) {
                        message = "No projects yet — create one in the Movie Editor first."
                    } else {
                        val target = projects.first()
                        val clip = ProjectClip(
                            id = UUID.randomUUID().toString(),
                            name = "TTS voice",
                            kind = "voice",
                            uri = lastAudioFile?.toURI()?.toString(),
                        )
                        container.projectRepository.load(target.id)?.let { loaded ->
                            val updated = loaded.copy(clips = loaded.clips + clip)
                            container.projectRepository.save(updated)
                            message = "Added voice to '${target.name}'"
                        }
                    }
                }) { Text("Add to most recent project") }
            }
        }

        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        if (message != null) Text(message.orEmpty(), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
    }
}