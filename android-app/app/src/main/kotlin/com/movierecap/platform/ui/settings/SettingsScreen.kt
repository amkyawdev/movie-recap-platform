package com.movierecap.platform.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import com.movierecap.platform.BuildConfig
import com.movierecap.platform.R
import androidx.core.content.FileProvider
import com.movierecap.platform.core.diagnostics.CrashLog
import com.movierecap.platform.core.security.KeystorePrefs
import com.movierecap.platform.core.settings.ThemeMode
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.ScreenColumn
import com.movierecap.platform.ui.theme.SectionCard
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** One provider-credential row (value is never read back from storage). */
data class SecretFieldState(
    val title: String,
    val help: String,
    val value: String,
    val isSet: Boolean,
    val onValueChange: (String) -> Unit,
    val onSave: () -> Unit,
    val onClear: () -> Unit,
)

/**
 * Settings: language, theme, provider credentials (Keystore-backed, never
 * plaintext), read-only active user, and about/admin info.
 */
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenResources: () -> Unit = {},
    hasCrashLog: Boolean = false,
    onShareCrashLog: () -> Unit = {},
    onClearCrashLog: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settings = container.appSettings
    val crashLog = remember { CrashLog.lastCrash(context) }
    var locale by rememberSaveable { mutableStateOf("en") }
    var themeMode by rememberSaveable { mutableStateOf(ThemeMode.DARK.name) }
    // Stored as a formatted label: AppUser itself is not Bundle-saveable.
    var userLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var accountMessage by rememberSaveable { mutableStateOf<String?>(null) }

    // Tokens (masked presence, not the value).
    var hfToken by rememberSaveable { mutableStateOf("") }
    var elevenKey by rememberSaveable { mutableStateOf("") }
    var openaiKey by rememberSaveable { mutableStateOf("") }
    var geminiKey by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        locale = settings.locale.first()
        themeMode = settings.themeMode.first()
    }

    val secretFields = listOf(
        SecretFieldState(
            title = "Hugging Face token",
            help = "Not used for TTS: HuggingFace free inference now requires pre-paid credits (HTTP 402). Kept for future use.",
            value = hfToken,
            isSet = container.keystorePrefs.has(KeystorePrefs.HF_TOKEN),
            onValueChange = { hfToken = it },
            onSave = {
                scope.launch {
                    container.keystorePrefs.put(KeystorePrefs.HF_TOKEN, hfToken.trim())
                    hfToken = ""
                    message = "Hugging Face token saved (encrypted)."
                }
            },
            onClear = {
                scope.launch {
                    container.keystorePrefs.remove(KeystorePrefs.HF_TOKEN)
                    message = "Hugging Face token removed."
                }
            },
        ),
        SecretFieldState(
            title = "ElevenLabs API key",
            help = "Cloud TTS with Burmese support (Eleven v4). Optional.",
            value = elevenKey,
            isSet = container.keystorePrefs.has(KeystorePrefs.ELEVENLABS_API_KEY),
            onValueChange = { elevenKey = it },
            onSave = {
                scope.launch {
                    container.keystorePrefs.put(KeystorePrefs.ELEVENLABS_API_KEY, elevenKey.trim())
                    elevenKey = ""
                    message = "ElevenLabs key saved (encrypted)."
                }
            },
            onClear = {
                scope.launch {
                    container.keystorePrefs.remove(KeystorePrefs.ELEVENLABS_API_KEY)
                    message = "ElevenLabs key removed."
                }
            },
        ),
        SecretFieldState(
            title = "OpenAI API key",
            help = "Used for SRT/TXT translation (TTS voices are English-optimised, so not used for Burmese audio).",
            value = openaiKey,
            isSet = container.keystorePrefs.has(KeystorePrefs.OPENAI_API_KEY),
            onValueChange = { openaiKey = it },
            onSave = {
                scope.launch {
                    container.keystorePrefs.put(KeystorePrefs.OPENAI_API_KEY, openaiKey.trim())
                    openaiKey = ""
                    message = "OpenAI key saved (encrypted)."
                }
            },
            onClear = {
                scope.launch {
                    container.keystorePrefs.remove(KeystorePrefs.OPENAI_API_KEY)
                    message = "OpenAI key removed."
                }
            },
        ),
        SecretFieldState(
            title = "Gemini API key",
            help = "Used for Gemini TTS (Burmese) and SRT/TXT translation.",
            value = geminiKey,
            isSet = container.keystorePrefs.has(KeystorePrefs.GEMINI_API_KEY),
            onValueChange = { geminiKey = it },
            onSave = {
                scope.launch {
                    container.keystorePrefs.put(KeystorePrefs.GEMINI_API_KEY, geminiKey.trim())
                    geminiKey = ""
                    message = "Gemini key saved (encrypted)."
                }
            },
            onClear = {
                scope.launch {
                    container.keystorePrefs.remove(KeystorePrefs.GEMINI_API_KEY)
                    message = "Gemini key removed."
                }
            },
        ),
    )

    LaunchedEffect(Unit) {
        runCatching { container.authRepository.me() }
            .onSuccess { userLabel = it?.let { user -> "${user.email} · status ${user.status}" } }
            .onFailure { accountMessage = it.message }
    }

    SettingsContent(
        locale = locale,
        themeMode = themeMode,
        userLabel = userLabel ?: accountMessage ?: "Not signed in / checking…",
        message = message,
        secretFields = secretFields,
        onLocaleChange = { code -> scope.launch { settings.setLocale(code); locale = code } },
        onThemeChange = { mode -> scope.launch { settings.setThemeMode(mode); themeMode = mode.name } },
        onOpenAccount = onOpenAccount,
        onOpenResources = onOpenResources,
        hasCrashLog = crashLog != null,
        onShareCrashLog = {
            runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    context.packageName + ".fileprovider",
                    CrashLog.file(context),
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Movie Render Studio crash log")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share crash log"))
            }
        },
        onClearCrashLog = { CrashLog.clear(context); message = "Crash log cleared." },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    locale: String,
    themeMode: String,
    userLabel: String,
    message: String?,
    secretFields: List<SecretFieldState>,
    onLocaleChange: (String) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenResources: () -> Unit = {},
    hasCrashLog: Boolean = false,
    onShareCrashLog: () -> Unit = {},
    onClearCrashLog: () -> Unit = {},
) {
    ScreenColumn {
        SectionCard {
            Text("Language / ဘာသာစကား", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val languages = listOf("en" to "English", "my" to "မြန်မာ")
                languages.forEachIndexed { index, (code, name) ->
                    SegmentedButton(
                        selected = locale == code,
                        onClick = { onLocaleChange(code) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = languages.size),
                    ) { Text(name) }
                }
            }
            // TODO(i18n): move the remaining screen copy into res/values/strings.xml
            // + values-my. Navigation and shared action labels are already
            // localised; the long help/security paragraphs still need a native
            // Burmese review before they are extracted.
            Text(
                "Navigation and action labels switch language now; the rest of the copy is being translated.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Theme", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = themeMode == mode.name,
                        onClick = { onThemeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = ThemeMode.entries.size),
                    ) { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                }
            }
        }

        Text("Provider configuration", style = MaterialTheme.typography.titleMedium)
        secretFields.forEach { field -> SecretFieldCard(field) }
        Text(
            "Security: provider credentials you enter here are stored with Android Keystore-backed AES-GCM on this device only. A server-side vault (Cloudflare Worker secrets) never ships the token to the app and is preferred when available; the tradeoff of device-local keys is that a compromised device could in principle read them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
        )
        if (message != null) {
            Text(message, color = MaterialTheme.colorScheme.primary)
        }

        Text("Resources", style = MaterialTheme.typography.titleMedium)
        SectionCard {
            Text(
                "Optional assets (fonts, models, effect packs) are downloaded on demand and can be removed to free space.",
                style = MaterialTheme.typography.bodySmall,
            )
            ToolButton("Manage downloaded resources", onClick = onOpenResources, modifier = Modifier.fillMaxWidth())
        }

        Text("Active user", style = MaterialTheme.typography.titleMedium)
        SectionCard {
            Text(userLabel, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Status is read-only on the app — account activation and suspension are managed by the admin bot.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ToolButton("Manage account & sessions", onClick = onOpenAccount, modifier = Modifier.fillMaxWidth())
        }

        Text("About", style = MaterialTheme.typography.titleMedium)
        SectionCard {
            Text(
                "Movie Render Studio build ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) — Inter UI font — native Android (Media3 Transformer) renderer.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "WebGL preview is a visualization only; final MP4 is rendered natively on-device.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Admin/Telegram control and resource manifests are server-side; see docs/CLOUDFLARE_DEPLOYMENT.md.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (hasCrashLog) {
                Text(
                    "A crash log was captured on the last run.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToolButton("Share crash log", onClick = onShareCrashLog)
                    ToolButton("Clear", onClick = onClearCrashLog)
                }
            }
        }
    }
}

@Composable
private fun SecretFieldCard(field: SecretFieldState) {
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(field.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                if (field.isSet) "set (encrypted)" else "not set",
                style = MaterialTheme.typography.labelSmall,
                color = if (field.isSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            )
        }
        OutlinedTextField(
            value = field.value,
            onValueChange = field.onValueChange,
            label = { Text(if (field.isSet) "Replace (leave blank to keep)" else "Paste token") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToolButton(stringResource(R.string.action_save), onClick = field.onSave, enabled = field.value.isNotBlank(), primary = true)
            ToolButton(stringResource(R.string.action_clear), onClick = field.onClear, enabled = field.isSet)
        }
        Text(field.help, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
}

@Preview(name = "Settings 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun SettingsLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        SettingsContent(
            locale = "en", themeMode = "DARK", userLabel = "user@gmail.com · status ACTIVE", message = null,
            secretFields = listOf(SecretFieldState("Hugging Face token", "Used for free TTS.", "", true, {}, {}, {})),
            onLocaleChange = {}, onThemeChange = {}, onOpenAccount = {},
        )
    }
}

@Preview(name = "Settings 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun SettingsDarkLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) {
        SettingsContent(
            locale = "my", themeMode = "SYSTEM", userLabel = "Not signed in / checking…", message = "Hugging Face token saved (encrypted).",
            secretFields = listOf(SecretFieldState("ElevenLabs API key", "Optional cloud TTS provider.", "sk-…", false, {}, {}, {})),
            onLocaleChange = {}, onThemeChange = {}, onOpenAccount = {},
        )
    }
}
