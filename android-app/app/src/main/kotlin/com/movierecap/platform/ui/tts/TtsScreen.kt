package com.movierecap.platform.ui.tts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.movierecap.platform.core.security.KeystorePrefs
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.editor.srt.SrtParser
import com.movierecap.platform.tts.TtsSettings
import com.movierecap.platform.tts.TtsVoice
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** UI model for a provider selector chip. */
data class TtsProviderOption(val id: String, val name: String, val enabled: Boolean)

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

    var providerId by rememberSaveable { mutableStateOf(mainProviderId) }
    var voices by remember { mutableStateOf<List<TtsVoice>>(emptyList()) }
    var voiceId by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var speed by rememberSaveable { mutableFloatStateOf(1f) }
    var pitch by rememberSaveable { mutableFloatStateOf(1f) }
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
    LaunchedEffect(providerId) {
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

    val providerOptions = remember {
        listOf(
            TtsProviderOption(
                id = container.huggingFaceTtsProvider.providerId,
                name = container.huggingFaceTtsProvider.displayName,
                enabled = container.keystorePrefs.has(KeystorePrefs.HF_TOKEN),
            ),
            TtsProviderOption(container.deviceTtsProvider.providerId, container.deviceTtsProvider.displayName, true),
            TtsProviderOption(
                id = container.elevenLabsTtsProvider.providerId,
                name = container.elevenLabsTtsProvider.displayName,
                enabled = container.keystorePrefs.has(KeystorePrefs.ELEVENLABS_API_KEY),
            ),
        )
    }
    val hfConfigured = remember { container.keystorePrefs.has(KeystorePrefs.HF_TOKEN) }

    TtsContent(
        providers = providerOptions,
        providerId = providerId,
        providerName = provider?.displayName,
        hfConfigured = hfConfigured,
        voices = voices,
        voiceId = voiceId,
        text = text,
        speed = speed,
        pitch = pitch,
        supportsSpeed = provider?.supportsSpeed == true,
        supportsPitch = provider?.supportsPitch == true,
        busy = busy,
        error = error,
        message = message,
        hasAudio = lastAudioBytes != null,
        projectCount = projects.size,
        onProviderChange = { providerId = it },
        onVoiceChange = { voiceId = it },
        onTextChange = { text = it },
        onSpeedChange = { speed = it },
        onPitchChange = { pitch = it },
        onImportSrt = { srtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) },
        onSynthesize = synthesize,
        onSaveAudio = { saveLauncher.launch("tts_${System.currentTimeMillis()}.wav") },
        onAddToProject = {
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
                    container.projectRepository.save(loaded.copy(clips = loaded.clips + clip))
                    message = "Added voice to '${target.name}'"
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TtsContent(
    providers: List<TtsProviderOption>,
    providerId: String,
    providerName: String?,
    hfConfigured: Boolean,
    voices: List<TtsVoice>,
    voiceId: String?,
    text: String,
    speed: Float,
    pitch: Float,
    supportsSpeed: Boolean,
    supportsPitch: Boolean,
    busy: Boolean,
    error: String?,
    message: String?,
    hasAudio: Boolean,
    projectCount: Int,
    onProviderChange: (String) -> Unit,
    onVoiceChange: (String) -> Unit,
    onTextChange: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onImportSrt: () -> Unit,
    onSynthesize: () -> Unit,
    onSaveAudio: () -> Unit,
    onAddToProject: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        item {
            Text("Provider", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                providers.forEach { p ->
                    FilterChip(
                        selected = providerId == p.id,
                        onClick = { if (p.enabled) onProviderChange(p.id) },
                        enabled = p.enabled,
                        label = { Text(if (p.enabled) p.name else "${p.name} (needs key)") },
                    )
                }
            }
        }

        if (!hfConfigured) {
            item {
                Text(
                    "Hugging Face free TTS needs a token → Settings → Hugging Face. Set it to use facebook/mms-tts-mya (free Burmese TTS).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }

        item { Text("Myanmar speaker profiles", style = MaterialTheme.typography.titleSmall) }

        if (voices.isEmpty()) {
            item {
                Text(
                    "No Myanmar voices from " + (providerName ?: "provider") +
                        ". This provider/account has no Burmese voice configured.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        } else {
            items(voices, key = { it.id }) { voice ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = voiceId == voice.id, onClick = { onVoiceChange(voice.id) })
                        Column(Modifier.weight(1f).padding(start = Spacing.xs)) {
                            Text(voice.name, style = MaterialTheme.typography.bodyLarge)
                            Text("id: ${voice.id}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        if (supportsSpeed || supportsPitch) {
            item {
                Text("Voice settings", style = MaterialTheme.typography.titleSmall)
                if (supportsSpeed) {
                    Text("Speed ${"%.2f".format(speed)}", style = MaterialTheme.typography.labelMedium)
                    Slider(value = speed, onValueChange = onSpeedChange, valueRange = 0.5f..2f)
                }
                if (supportsPitch) {
                    Text("Pitch ${"%.2f".format(pitch)}", style = MaterialTheme.typography.labelMedium)
                    Slider(value = pitch, onValueChange = onPitchChange, valueRange = 0.5f..2f)
                }
            }
        }

        item {
            OutlinedButton(onClick = onImportSrt, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Import SRT (loads cue texts below)")
            }
        }

        item {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                label = { Text("Text to speak") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
            )
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onSynthesize,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Generate")
                    }
                }
                if (hasAudio) {
                    ToolButton("Save audio…", onClick = onSaveAudio)
                }
            }
        }

        if (hasAudio) {
            item {
                ToolButton(
                    label = if (projectCount > 0) "Add to most recent project" else "Add to project",
                    onClick = onAddToProject,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (error != null) {
            item { Text(error, color = MaterialTheme.colorScheme.error) }
        }
        if (message != null) {
            item { Text(message, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Preview(name = "TTS 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun TtsLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        TtsContent(
            providers = listOf(
                TtsProviderOption("hf", "Hugging Face", true),
                TtsProviderOption("device", "Device voices", true),
                TtsProviderOption("el", "ElevenLabs", false),
            ),
            providerId = "device", providerName = "Device voices", hfConfigured = true,
            voices = listOf(TtsVoice("my-mm-1", "Myanmar (Female)")),
            voiceId = "my-mm-1", text = "မင်္ဂလာပါ", speed = 1f, pitch = 1f,
            supportsSpeed = true, supportsPitch = true, busy = false, error = null,
            message = null, hasAudio = true, projectCount = 1,
            onProviderChange = {}, onVoiceChange = {}, onTextChange = {}, onSpeedChange = {},
            onPitchChange = {}, onImportSrt = {}, onSynthesize = {}, onSaveAudio = {}, onAddToProject = {},
        )
    }
}

@Preview(name = "TTS 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun TtsDarkLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) {
        TtsContent(
            providers = listOf(TtsProviderOption("hf", "Hugging Face", false)),
            providerId = "hf", providerName = "Hugging Face", hfConfigured = false,
            voices = emptyList(), voiceId = null, text = "", speed = 1f, pitch = 1f,
            supportsSpeed = false, supportsPitch = false, busy = false,
            error = "Hugging Face reports no Myanmar voice. Check the provider config.",
            message = null, hasAudio = false, projectCount = 0,
            onProviderChange = {}, onVoiceChange = {}, onTextChange = {}, onSpeedChange = {},
            onPitchChange = {}, onImportSrt = {}, onSynthesize = {}, onSaveAudio = {}, onAddToProject = {},
        )
    }
}
