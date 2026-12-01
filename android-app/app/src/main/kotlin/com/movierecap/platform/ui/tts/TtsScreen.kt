package com.movierecap.platform.ui.tts

import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.movierecap.platform.core.security.KeystorePrefs
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.project.ProjectClip
import com.movierecap.platform.editor.srt.SrtCue
import com.movierecap.platform.editor.srt.SrtParser
import com.movierecap.platform.translate.NoTranslator
import com.movierecap.platform.translate.SrtTranslator
import com.movierecap.platform.tts.ScriptImporter
import com.movierecap.platform.tts.TtsSettings
import com.movierecap.platform.tts.TtsVoice
import com.movierecap.platform.tts.VoiceCatalogProvider
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** UI model for a provider selector chip. */
data class TtsProviderOption(val id: String, val name: String, val enabled: Boolean, val badge: String? = null)

/** Everything the TTS screen renders. */
data class TtsUiState(
    val providers: List<TtsProviderOption> = emptyList(),
    val providerId: String = "",
    val providerName: String? = null,
    val providerIsOffline: Boolean = false,
    val translatorName: String = "",
    val translatorAvailable: Boolean = false,
    val targetLanguage: String = "my",
    val translating: Boolean = false,
    val hasSrtSource: Boolean = false,
    val hasTranslatedSrt: Boolean = false,
    val myanmarVoices: List<TtsVoice> = emptyList(),
    val otherVoices: List<TtsVoice> = emptyList(),
    val showOtherVoices: Boolean = false,
    val voiceId: String? = null,
    val text: String = "",
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val supportsSpeed: Boolean = false,
    val supportsPitch: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val hasAudio: Boolean = false,
    val audioBytes: Int = 0,
    val playing: Boolean = false,
    val projectCount: Int = 0,
)

/** Callbacks for the TTS screen; defaults make previews trivial. */
data class TtsActions(
    val onProviderChange: (String) -> Unit = {},
    val onVoiceChange: (String) -> Unit = {},
    val onToggleOtherVoices: () -> Unit = {},
    val onTextChange: (String) -> Unit = {},
    val onSpeedChange: (Float) -> Unit = {},
    val onPitchChange: (Float) -> Unit = {},
    val onImportFile: () -> Unit = {},
    val onSynthesize: () -> Unit = {},
    val onTogglePlay: () -> Unit = {},
    val onSaveAudio: () -> Unit = {},
    val onAddToProject: () -> Unit = {},
    val onOpenTtsSettings: () -> Unit = {},
    val onTargetChange: (String) -> Unit = {},
    val onTranslateText: () -> Unit = {},
    val onTranslateSrt: () -> Unit = {},
    val onExportSrt: () -> Unit = {},
)

/**
 * Text-to-Speech generator.
 *
 * Defaults to the on-device (offline) engine, because it is the only provider
 * that works without network or a key. Cloud providers stay available but are
 * honest about what they can do — see the HuggingFace note in the UI.
 */
@Composable
fun TtsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var providerId by rememberSaveable { mutableStateOf(container.deviceTtsProvider.providerId) }
    var voices by remember { mutableStateOf<List<TtsVoice>>(emptyList()) }
    var catalog by remember { mutableStateOf<List<TtsVoice>>(emptyList()) }
    var showOtherVoices by rememberSaveable { mutableStateOf(false) }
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

    // SRT/TXT translation (replaces the dead HuggingFace TTS slot).
    val translator = remember { container.translator() }
    var targetLanguage by rememberSaveable { mutableStateOf("my") }
    var translating by remember { mutableStateOf(false) }
    var importedCues by remember { mutableStateOf<List<SrtCue>?>(null) }
    var translatedSrt by remember { mutableStateOf<String?>(null) }

    val provider = remember(providerId) {
        listOf(
            container.deviceTtsProvider,
            container.geminiTtsProvider,
            container.elevenLabsTtsProvider,
        ).firstOrNull { it.providerId == providerId }
    }

    // Audio preview of the generated clip.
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
        val file = lastAudioFile ?: return@LaunchedEffect
        runCatching {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
        }
    }

    // Reload voices on provider change; clear stale status first.
    LaunchedEffect(providerId) {
        error = null
        message = null
        lastAudioBytes = null
        lastAudioFile = null
        voiceId = null
        voices = emptyList()
        catalog = emptyList()
        val p = provider ?: return@LaunchedEffect
        runCatching { p.myanmarVoices() }
            .onSuccess { voices = it; voiceId = it.firstOrNull()?.id }
            .onFailure { error = it.message }
        if (p is VoiceCatalogProvider) {
            runCatching { p.voices() }.onSuccess { catalog = it }
        }
        // Always land on a usable voice: the provider's Burmese voice when it
        // has one, otherwise the first installed voice (clearly labelled in the
        // list), so Generate never fails with "pick a speaker voice first".
        if (voiceId == null) {
            voiceId = voices.firstOrNull()?.id ?: catalog.firstOrNull()?.id
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { raw ->
                if (raw == null) {
                    error = "Could not read that file."
                } else {
                    val imported = ScriptImporter.fromFileContent(raw)
                    text = imported.text
                    importedCues = runCatching { SrtParser.parse(raw).cues }
                        .getOrNull()?.takeIf { it.isNotEmpty() }
                    translatedSrt = null
                    message = imported.message
                    error = if (imported.text.isEmpty()) "The file was empty." else null
                }
            }.onFailure { error = "Could not read that file: ${it.message}" }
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
            error = "Type or import some text first."
        } else if (chosenVoice.isNullOrBlank()) {
            error = "No speaker voice is available. Install a Burmese voice (button above) or pick one from the list."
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
                id = container.deviceTtsProvider.providerId,
                name = container.deviceTtsProvider.displayName,
                enabled = true,
                badge = "offline",
            ),
            TtsProviderOption(
                id = container.geminiTtsProvider.providerId,
                name = container.geminiTtsProvider.displayName,
                enabled = container.keystorePrefs.has(KeystorePrefs.GEMINI_API_KEY),
                badge = "Burmese",
            ),
            TtsProviderOption(
                id = container.elevenLabsTtsProvider.providerId,
                name = container.elevenLabsTtsProvider.displayName,
                enabled = container.keystorePrefs.has(KeystorePrefs.ELEVENLABS_API_KEY),
                badge = "Burmese",
            ),
        )
    }
    val srtSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val payload = translatedSrt
        if (uri != null && payload != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(payload.toByteArray()) }
                message = "Translated SRT saved"
            }.onFailure { error = it.message }
        }
    }

    val openTtsSettings: () -> Unit = {
        val intents = listOf(
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
            Intent("com.android.settings.TTS_SETTINGS"),
        )
        val opened = intents.any { intent ->
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
        if (!opened) error = "Could not open the system text-to-speech settings."
    }

    val otherVoices = remember(voices, catalog) {
        val myanmarIds = voices.map { it.id }.toSet()
        catalog.filterNot { it.id in myanmarIds }
    }

    TtsContent(
        state = TtsUiState(
            providers = providerOptions,
            providerId = providerId,
            providerName = provider?.displayName,
            providerIsOffline = providerId == container.deviceTtsProvider.providerId,
            translatorName = translator.displayName,
            translatorAvailable = translator !is NoTranslator,
            targetLanguage = targetLanguage,
            translating = translating,
            hasSrtSource = importedCues != null,
            hasTranslatedSrt = translatedSrt != null,
            myanmarVoices = voices,
            otherVoices = otherVoices,
            showOtherVoices = showOtherVoices,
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
            audioBytes = lastAudioBytes?.size ?: 0,
            playing = playing,
            projectCount = projects.size,
        ),
        actions = TtsActions(
            onProviderChange = { providerId = it },
            onVoiceChange = { voiceId = it },
            onToggleOtherVoices = { showOtherVoices = !showOtherVoices },
            onTextChange = { text = it },
            onSpeedChange = { speed = it },
            onPitchChange = { pitch = it },
            onImportFile = { importLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) },
            onSynthesize = synthesize,
            onTogglePlay = {
                if (playing) {
                    player.pause()
                } else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                    player.play()
                }
            },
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
                        projects = container.projectRepository.list()
                        message = "Added voice to '${target.name}'"
                    }
                }
            },
            onOpenTtsSettings = openTtsSettings,
            onTargetChange = { targetLanguage = it },
            onTranslateText = {
                if (text.isBlank()) {
                    error = "Type or import some text first."
                } else if (translator is NoTranslator) {
                    error = "Add a Gemini or OpenAI API key in Settings to translate."
                } else {
                    translating = true
                    error = null
                    scope.launch {
                        runCatching { SrtTranslator.translateText(text, translator, targetLanguage) }
                            .onSuccess { text = it; message = "Translated to ${targetLanguage.uppercase()}" }
                            .onFailure { error = it.message }
                        translating = false
                    }
                }
            },
            onTranslateSrt = {
                val cues = importedCues
                if (cues == null) {
                    error = "Import an SRT file first."
                } else if (translator is NoTranslator) {
                    error = "Add a Gemini or OpenAI API key in Settings to translate."
                } else {
                    translating = true
                    error = null
                    scope.launch {
                        runCatching { SrtTranslator.translateCues(cues, translator, targetLanguage) }
                            .onSuccess { out ->
                                importedCues = out
                                text = out.joinToString("\n") { it.text }
                                translatedSrt = SrtParser.toSrt(out)
                                message = "Translated ${out.size} cues"
                            }
                            .onFailure { error = it.message }
                        translating = false
                    }
                }
            },
            onExportSrt = { srtSaveLauncher.launch("translated_${System.currentTimeMillis()}.srt") },
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TtsContent(state: TtsUiState, actions: TtsActions) {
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
                state.providers.forEach { p ->
                    FilterChip(
                        selected = state.providerId == p.id,
                        onClick = { if (p.enabled) actions.onProviderChange(p.id) },
                        enabled = p.enabled,
                        label = {
                            Text(
                                buildString {
                                    append(p.name)
                                    if (!p.enabled) append(" (needs key)")
                                    if (p.badge != null) append(" · ${p.badge}")
                                },
                            )
                        },
                    )
                }
            }
        }

        item {
            Card {
                Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text("Translate SRT / TXT", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (state.translatorAvailable) "Translator: ${state.translatorName}"
                        else "No translator key yet — add a Gemini or OpenAI key in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.translatorAvailable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                    Text(
                        "HuggingFace free inference now requires pre-paid credits (HTTP 402), so translation runs on your Gemini or OpenAI key.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        listOf("my" to "မြန်မာ", "en" to "English").forEach { (code, label) ->
                            FilterChip(
                                selected = state.targetLanguage == code,
                                onClick = { actions.onTargetChange(code) },
                                label = { Text(label) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToolButton(
                            label = if (state.translating) "Translating…" else "Translate text",
                            onClick = actions.onTranslateText,
                            enabled = state.translatorAvailable && !state.translating,
                            primary = true,
                        )
                        if (state.hasSrtSource) {
                            ToolButton(
                                label = "Translate SRT (keep timings)",
                                onClick = actions.onTranslateSrt,
                                enabled = state.translatorAvailable && !state.translating,
                            )
                        }
                        if (state.hasTranslatedSrt) {
                            ToolButton("Export translated SRT", onClick = actions.onExportSrt)
                        }
                    }
                }
            }
        }

        if (state.providerIsOffline && state.myanmarVoices.isEmpty()) {
            item {
                Card {
                    Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text("No Burmese voice installed on this device", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "The offline engine can only speak Burmese if a Burmese voice pack is installed. Install one, then come back — everything stays on-device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ToolButton("Install voice / open TTS settings", onClick = actions.onOpenTtsSettings)
                    }
                }
            }
        }

        item { Text("Speaker voice", style = MaterialTheme.typography.titleSmall) }

        if (state.myanmarVoices.isEmpty() && state.otherVoices.isEmpty()) {
            item {
                Text(
                    "No voices available from " + (state.providerName ?: "this provider") + ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        items(state.myanmarVoices, key = { it.id }) { voice ->
            VoiceRow(
                voice = voice,
                selected = state.voiceId == voice.id,
                subtitle = voice.labels["locale"] ?: voice.id,
                onSelect = { actions.onVoiceChange(voice.id) },
            )
        }

        if (state.otherVoices.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Other installed voices (${state.otherVoices.size})",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    ToolButton(
                        label = if (state.showOtherVoices) "Hide" else "Show",
                        onClick = actions.onToggleOtherVoices,
                    )
                }
            }
            if (state.showOtherVoices) {
                item {
                    Text(
                        "These voices are not Burmese and will mispronounce Myanmar text.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                items(state.otherVoices, key = { it.id }) { voice ->
                    VoiceRow(
                        voice = voice,
                        selected = state.voiceId == voice.id,
                        subtitle = voice.labels["locale"] ?: voice.id,
                        onSelect = { actions.onVoiceChange(voice.id) },
                    )
                }
            }
        }

        if (state.supportsSpeed || state.supportsPitch) {
            item {
                Text("Voice settings", style = MaterialTheme.typography.titleSmall)
                if (state.supportsSpeed) {
                    Text("Speed ${"%.2f".format(Locale.US, state.speed)}", style = MaterialTheme.typography.labelMedium)
                    Slider(value = state.speed, onValueChange = actions.onSpeedChange, valueRange = 0.5f..2f)
                }
                if (state.supportsPitch) {
                    Text("Pitch ${"%.2f".format(Locale.US, state.pitch)}", style = MaterialTheme.typography.labelMedium)
                    Slider(value = state.pitch, onValueChange = actions.onPitchChange, valueRange = 0.5f..2f)
                }
            }
        }

        item {
            OutlinedButton(
                onClick = actions.onImportFile,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Import SRT or TXT")
            }
        }

        item {
            OutlinedTextField(
                value = state.text,
                onValueChange = actions.onTextChange,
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
                    onClick = actions.onSynthesize,
                    enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    if (state.busy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Generate")
                    }
                }
                if (state.hasAudio) {
                    IconButton(onClick = actions.onTogglePlay) {
                        Icon(
                            imageVector = if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.playing) "Pause generated audio" else "Play generated audio",
                        )
                    }
                    Text(
                        "${state.audioBytes / 1024} KB",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        if (state.hasAudio) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToolButton("Save audio…", onClick = actions.onSaveAudio)
                    ToolButton(
                        label = if (state.projectCount > 0) "Add to latest project" else "Add to project",
                        onClick = actions.onAddToProject,
                    )
                }
            }
        }

        if (state.error != null) {
            item { Text(state.error, color = MaterialTheme.colorScheme.error) }
        }
        if (state.message != null) {
            item { Text(state.message, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun VoiceRow(voice: TtsVoice, selected: Boolean, subtitle: String, onSelect: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onSelect)
            Column(Modifier.weight(1f).padding(start = Spacing.xs)) {
                Text(voice.name, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Preview(name = "TTS offline 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun TtsOfflineLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        TtsContent(
            state = TtsUiState(
                providers = listOf(
                    TtsProviderOption("device", "On-device (offline)", true, "offline"),
                    TtsProviderOption("huggingface", "HuggingFace (free TTS)", false, "unavailable"),
                    TtsProviderOption("elevenlabs", "ElevenLabs (cloud)", false, "cloud"),
                ),
                providerId = "device",
                providerName = "On-device (offline)",
                providerIsOffline = true,
                translatorName = "Gemini (gemini-3.8-flash)",
                translatorAvailable = true,
                myanmarVoices = listOf(
                    TtsVoice("my-mm-x", "Myanmar · high", mapOf("locale" to "my-MM")),
                ),
                otherVoices = listOf(TtsVoice("en-us-x", "English (United States) · normal", mapOf("locale" to "en-US"))),
                voiceId = "my-mm-x",
                text = "မင်္ဂလာပါ",
                supportsSpeed = true,
                supportsPitch = true,
                hasAudio = true,
                audioBytes = 48_000,
                projectCount = 1,
                message = "Loaded 4 subtitle cues",
            ),
            actions = TtsActions(),
        )
    }
}

@Preview(name = "TTS no voice 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun TtsNoVoiceDarkPreview() {
    MovieRecapTheme(darkTheme = true) {
        TtsContent(
            state = TtsUiState(
                providers = listOf(TtsProviderOption("device", "On-device (offline)", true, "offline")),
                providerId = "device",
                providerName = "On-device (offline)",
                providerIsOffline = true,
                translatorAvailable = false,
                myanmarVoices = emptyList(),
                otherVoices = listOf(TtsVoice("en-gb-x", "English (United Kingdom) · normal", mapOf("locale" to "en-GB"))),
                text = "",
                supportsSpeed = true,
                supportsPitch = true,
                error = "Pick a speaker voice first.",
            ),
            actions = TtsActions(),
        )
    }
}
