package com.movierecap.platform.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.movierecap.platform.auth.AuthRepository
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
    var sessions by remember { mutableStateOf(emptyList<com.movierecap.platform.auth.SessionInfo>()) }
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

    Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedButton(onClick = onBack) { Text("← Back") }
        Text("Account", style = MaterialTheme.typography.headlineMedium)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Signed in as: ${email ?: "…"} (device $deviceId)")
                Button(onClick = {
                    scope.launch {
                        runCatching { authRepository.generatePairingCode() }
                            .onSuccess { pairingCode = it.code; message = "Send /link ${it.code} to the bot." }
                            .onFailure { message = it.message }
                    }
                }) { Text("Generate Telegram link code") }
                if (pairingCode != null) {
                    Text(pairingCode.orEmpty(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
                }
            }
        }

        Text("Active sessions", style = MaterialTheme.typography.titleMedium)
        sessions.forEach { s ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${s.deviceName ?: s.deviceId}")
                OutlinedButton(onClick = {
                    scope.launch {
                        runCatching { authRepository.revokeSession(s.id) }.onSuccess { refresh() }
                    }
                }) { Text("Revoke") }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                scope.launch {
                    runCatching {
                        authRepository.logout()
                        onSignedOut()
                    }.onFailure { message = it.message }
                }
            }) { Text("Log out this device") }
            OutlinedButton(onClick = {
                scope.launch {
                    runCatching {
                        authRepository.logoutAll()
                    }.onSuccess { message = "Revoked all other sessions" }
                }
            }) { Text("Log out all sessions") }
        }

        if (message != null) {
            Text(message.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}