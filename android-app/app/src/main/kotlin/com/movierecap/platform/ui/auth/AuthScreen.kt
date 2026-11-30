package com.movierecap.platform.ui.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movierecap.platform.auth.AuthRepository
import com.movierecap.platform.core.network.ApiException
import kotlinx.coroutines.launch

/**
 * Passwordless email-OTP sign in/up. If the backend has no email provider
 * configured it returns 501 and we surface that blocker clearly (never a fake
 * success). The same screen serves registration and login.
 */
@Composable
fun AuthScreen(
    authRepository: AuthRepository,
    deviceId: String,
    deviceName: String,
    initialChecking: Boolean,
    onAuthenticated: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf(if (initialChecking) "checking" else "email") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // The session check may complete after first composition; move off the
    // "checking" spinner the moment it does so it can never hang.
    LaunchedEffect(initialChecking) {
        if (!initialChecking && phase == "checking") phase = "email"
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        Text("Movie Recap", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Passwordless email verification", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(32.dp))

        when (phase) {
            "checking" -> CircularProgressIndicator()
            "email" -> {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            runCatching { authRepository.requestOtp(email) }
                                .onSuccess { phase = "code" }
                                .onFailure { e -> error = e.readable() }
                            busy = false
                        }
                    },
                    enabled = !busy && email.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Send code") }
            }
            "code" -> {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = { Text("6-digit code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            runCatching {
                                authRepository.verifyOtp(email, code, deviceId, deviceName)
                            }
                                .onSuccess { onAuthenticated() }
                                .onFailure { e -> error = e.readable() }
                            busy = false
                        }
                    },
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Verify & continue") }
                Spacer(Modifier.height(4.dp))
                TextButtonRow(onResend = {
                    scope.launch {
                        runCatching { authRepository.requestOtp(email) }
                            .onFailure { error = it.readable() }
                    }
                })
            }
        }

        if (error != null) {
            Spacer(Modifier.height(16.dp))
            Text(
                error.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (busy) {
            Spacer(Modifier.height(16.dp))
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun TextButtonRow(onResend: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Button(onClick = onResend, modifier = Modifier.fillMaxWidth()) { Text("Resend code") }
    }
}

private fun Throwable.readable(): String = when (this) {
    is ApiException -> message ?: "Request failed"
    else -> message ?: "Request failed"
}