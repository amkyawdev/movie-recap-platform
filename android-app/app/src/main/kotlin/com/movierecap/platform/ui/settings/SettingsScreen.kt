package com.movierecap.platform.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.movierecap.platform.BuildConfig
import com.movierecap.platform.auth.AppUser
import com.movierecap.platform.core.security.KeystorePrefs
import com.movierecap.platform.core.settings.ThemeMode
import com.movierecap.platform.di.AppContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Settings: language, theme, provider credentials (Keystore-backed, never
 * plaintext), read-only active user, and about/admin info.
 */
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings = container.appSettings
    var locale by remember { mutableStateOf("en") }
    var themeMode by remember { mutableStateOf(ThemeMode.DARK.name) }
    var user by remember { mutableStateOf<AppUser?>(null) }
    var accountMessage by remember { mutableStateOf<String?>(null) }

    // Tokens (masked presence, not the value).
    var hfToken by remember { mutableStateOf("") }
    var elevenKey by remember { mutableStateOf("") }
    var openaiKey by remember { mutableStateOf("") }
    var geminiKey by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        locale = settings.locale.first()
        themeMode = settings.themeMode.first()
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onBack) { Text("← Back") }
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
        }

        // ---- Language & theme ---------------------------------------------
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Language / ဘာသာစကား", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("en" to "English", "my" to "မြန်မာ").forEach { (code, name) ->
                        Button(
                            onClick = { scope.launch { settings.setLocale(code); locale = code } },
                            enabled = locale != code,
                        ) { Text(name) }
                    }
                }
                Text(
                    "UI translation is rolling out; this preference persists now.",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text("Theme", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        Button(
                            onClick = { scope.launch { settings.setThemeMode(mode); themeMode = mode.name } },
                            enabled = themeMode != mode.name,
                        ) { Text(mode.name) }
                    }
                }
            }
        }

        // ---- Providers (credentials stay encrypted on-device) ----------------
        Text("Provider configuration", style = MaterialTheme.typography.titleMedium)
        SecretFieldCard(
            title = "Hugging Face token",
            help = "Used for free TTS (facebook/mms-tts-mya). Stored Keystore-encrypted; prefer a server-side vault when available.",
            current = hfToken,
            isSet = container.keystorePrefs.has(KeystorePrefs.HF_TOKEN),
            onSave = { scope.launch {
                container.keystorePrefs.put(KeystorePrefs.HF_TOKEN, hfToken.trim())
                hfToken = ""
                message = "Hugging Face token saved (encrypted)."
            } },
            onClear = { scope.launch { container.keystorePrefs.remove(KeystorePrefs.HF_TOKEN); message = "Hugging Face token removed." } },
            onValueChange = { hfToken = it },
        )
        SecretFieldCard(
            title = "ElevenLabs API key",
            help = "Optional cloud TTS provider.",
            current = elevenKey,
            isSet = container.keystorePrefs.has(KeystorePrefs.ELEVENLABS_API_KEY),
            onSave = { scope.launch {
                container.keystorePrefs.put(KeystorePrefs.ELEVENLABS_API_KEY, elevenKey.trim())
                elevenKey = ""
                message = "ElevenLabs key saved (encrypted)."
            } },
            onClear = { scope.launch { container.keystorePrefs.remove(KeystorePrefs.ELEVENLABS_API_KEY); message = "ElevenLabs key removed." } },
            onValueChange = { elevenKey = it },
        )
        SecretFieldCard(
            title = "OpenAI API key",
            help = "Reserved for a future server-side provider; not used by the current build.",
            current = openaiKey,
            isSet = container.keystorePrefs.has(KeystorePrefs.OPENAI_API_KEY),
            onSave = { scope.launch { container.keystorePrefs.put(KeystorePrefs.OPENAI_API_KEY, openaiKey.trim()); openaiKey = ""; message = "OpenAI key saved (encrypted)." } },
            onClear = { scope.launch { container.keystorePrefs.remove(KeystorePrefs.OPENAI_API_KEY); message = "OpenAI key removed." } },
            onValueChange = { openaiKey = it },
        )
        SecretFieldCard(
            title = "Gemini API key",
            help = "Reserved for a future server-side provider; not used by the current build.",
            current = geminiKey,
            isSet = container.keystorePrefs.has(KeystorePrefs.GEMINI_API_KEY),
            onSave = { scope.launch { container.keystorePrefs.put(KeystorePrefs.GEMINI_API_KEY, geminiKey.trim()); geminiKey = ""; message = "Gemini key saved (encrypted)." } },
            onClear = { scope.launch { container.keystorePrefs.remove(KeystorePrefs.GEMINI_API_KEY); message = "Gemini key removed." } },
            onValueChange = { geminiKey = it },
        )
        Text(
            "Security: provider credentials you enter here are stored with Android Keystore-backed AES-GCM on this device only. A server-side vault (Cloudflare Worker secrets) never ships the token to the app and is preferred when available; the tradeoff of device-local keys is that a compromised device could in principle read them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
        )
        if (message != null) Text(message.orEmpty(), color = MaterialTheme.colorScheme.primary)

        // ---- Active user (read-only) ----------------------------------------
        Text("Active user", style = MaterialTheme.typography.titleMedium)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LaunchedEffect(Unit) {
                    runCatching { container.authRepository.me() }
                        .onSuccess { user = it }
                        .onFailure { accountMessage = it.message }
                }
                Text(
                    user?.let { "${it.email} · status ${it.status}" } ?: accountMessage ?: "Not signed in / checking…",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onOpenAccount) { Text("Manage account & sessions") }
            }
        }

        // ---- About / docs ----------------------------------------------------
        Text("About", style = MaterialTheme.typography.titleMedium)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Movie Render Studio build ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) — native Android (Media3 Transformer) renderer.", style = MaterialTheme.typography.bodySmall)
                Text("WebGL preview is a visualization only; final MP4 is rendered natively on-device.", style = MaterialTheme.typography.bodySmall)
                Text("Admin/Telegram control and resource manifests are server-side; see docs/CLOUDFLARE_DEPLOYMENT.md.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SecretFieldCard(
    title: String,
    help: String,
    current: String,
    isSet: Boolean,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onValueChange: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(if (isSet) "set (encrypted)" else "not set", style = MaterialTheme.typography.labelSmall, color = if (isSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary)
            }
            OutlinedTextField(
                value = current,
                onValueChange = onValueChange,
                label = { Text(if (isSet) "Replace (leave blank to keep)" else "Paste token") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSave, enabled = current.isNotBlank()) { Text("Save") }
                OutlinedButton(onClick = onClear, enabled = isSet) { Text("Clear") }
            }
            Text(help, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}