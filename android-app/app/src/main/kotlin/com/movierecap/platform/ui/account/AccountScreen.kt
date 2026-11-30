package com.movierecap.platform.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import com.movierecap.platform.R
import com.movierecap.platform.auth.AuthRepository
import com.movierecap.platform.auth.SessionInfo
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.ScreenColumn
import com.movierecap.platform.ui.theme.SectionCard
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton
import kotlinx.coroutines.launch

/**
 * Account control: identity, session listing/revocation, Telegram pairing-code
 * generation (code is entered in the bot with /link CODE), logout / logout-all.
 */
@Composable
fun AccountScreen(
    authRepository: AuthRepository,
    deviceId: String,
    onBack: () -> Unit,
    onSignedOut: () -> Unit,
) {
    var email by remember { mutableStateOf<String?>(null) }
    var sessions by remember { mutableStateOf(emptyList<SessionInfo>()) }
    var pairingCode by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val refresh: () -> Unit = {
        scope.launch {
            runCatching {
                val me = authRepository.me()
                email = me?.email
                sessions = authRepository.sessions()
            }.onFailure { message = it.message }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    AccountContent(
        email = email,
        deviceId = deviceId,
        sessions = sessions,
        pairingCode = pairingCode,
        message = message,
        onBack = onBack,
        onGeneratePairingCode = {
            scope.launch {
                runCatching { authRepository.generatePairingCode() }
                    .onSuccess { pairingCode = it.code; message = "Send /link ${it.code} to the bot." }
                    .onFailure { message = it.message }
            }
        },
        onRevoke = { session ->
            scope.launch {
                runCatching { authRepository.revokeSession(session.id) }.onSuccess { refresh() }
            }
        },
        onLogout = {
            scope.launch {
                runCatching {
                    authRepository.logout()
                    onSignedOut()
                }.onFailure { message = it.message }
            }
        },
        onLogoutAll = {
            scope.launch {
                runCatching { authRepository.logoutAll() }
                    .onSuccess { message = "Revoked all other sessions" }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountContent(
    email: String?,
    deviceId: String,
    sessions: List<SessionInfo>,
    pairingCode: String?,
    message: String?,
    onBack: () -> Unit,
    onGeneratePairingCode: () -> Unit,
    onRevoke: (SessionInfo) -> Unit,
    onLogout: () -> Unit,
    onLogoutAll: () -> Unit,
) {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Account", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { padding ->
        ScreenColumn(modifier = Modifier.padding(padding)) {
            SectionCard {
                Text("Signed in as: ${email ?: "…"}")
                Text("Device $deviceId", style = MaterialTheme.typography.labelMedium)
                Button(onClick = onGeneratePairingCode, modifier = Modifier.fillMaxWidth()) {
                    Text("Generate Telegram link code")
                }
                if (pairingCode != null) {
                    Text(pairingCode, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
                }
            }

            Text("Active sessions", style = MaterialTheme.typography.titleMedium)
            if (sessions.isEmpty()) {
                Text("No other active sessions.", style = MaterialTheme.typography.bodySmall)
            }
            sessions.forEach { session ->
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(session.deviceName ?: session.deviceId)
                            session.lastUsedAt?.let {
                                Text("Last used $it", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        ToolButton("Revoke", onClick = { onRevoke(session) })
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), modifier = Modifier.fillMaxWidth()) {
                ToolButton("Log out", onClick = onLogout, primary = true)
                ToolButton("Log out all", onClick = onLogoutAll)
            }

            if (message != null) {
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Preview(name = "Account 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun AccountLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        AccountContent(
            email = "user@gmail.com",
            deviceId = "a1b2c3",
            sessions = listOf(SessionInfo(id = "1", deviceId = "d1", deviceName = "Pixel 7")),
            pairingCode = "482913",
            message = null,
            onBack = {}, onGeneratePairingCode = {}, onRevoke = {}, onLogout = {}, onLogoutAll = {},
        )
    }
}

@Preview(name = "Account 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun AccountDarkLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) {
        AccountContent(
            email = "user@gmail.com",
            deviceId = "a1b2c3",
            sessions = emptyList(),
            pairingCode = null,
            message = "Network error",
            onBack = {}, onGeneratePairingCode = {}, onRevoke = {}, onLogout = {}, onLogoutAll = {},
        )
    }
}
