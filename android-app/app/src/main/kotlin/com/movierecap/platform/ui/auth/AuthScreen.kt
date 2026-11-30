package com.movierecap.platform.ui.auth

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movierecap.platform.R
import com.movierecap.platform.auth.AuthRepository
import com.movierecap.platform.auth.PendingApprovalException
import com.movierecap.platform.core.network.ApiException
import kotlinx.coroutines.launch

/**
 * Auth pages: branded header (logo + app name), Login / Register tabs,
 * auto-generated email OTP codes, pending-approval state, and a "Contact
 * Admin" button pointing to the operator's TikTok.
 *
 * Registration: username + email -> code -> verify (creates a PENDING account
 * that the Telegram bot admin approves). Login: email -> auto code -> verify.
 */
@Composable
fun AuthScreen(
    authRepository: AuthRepository,
    deviceId: String,
    deviceName: String,
    initialChecking: Boolean,
    onAuthenticated: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf("login") } // login | register
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf(if (initialChecking) "checking" else "email") }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    // Session check may finish after first composition; never stay on "checking".
    LaunchedEffect(initialChecking) {
        if (!initialChecking && phase == "checking") phase = "email"
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(56.dp))
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = "Movie Render Studio logo",
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text("MOVIE RENDER STUDIO", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text("Edit · Narrate (Myanmar) · Render on-device", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(22.dp))

        when (phase) {
            "checking" -> CircularProgressIndicator()
            "email" -> {
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { mode = "login" }, enabled = mode != "login", modifier = Modifier.weight(1f)) { Text("Login") }
                    Button(onClick = { mode = "register" }, enabled = mode != "register", modifier = Modifier.weight(1f)) { Text("Register") }
                }

                if (mode == "register") {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("User Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Gmail") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        pending = false
                        scope.launch {
                            runCatching {
                                if (mode == "register") authRepository.requestOtpForRegistration(email.trim())
                                else authRepository.requestOtp(email.trim())
                            }.onSuccess { code = ""; phase = "code" }
                                .onFailure { e -> error = e.readable() }
                            busy = false
                        }
                    },
                    enabled = !busy && email.isNotBlank() && (mode != "register" || username.isNotBlank()),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (mode == "register") "Register & send code" else "Send code") }

                if (mode == "register") {
                    Spacer(Modifier.height(6.dp))
                    Text("New registrations are reviewed by an admin before you can sign in.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
            "code" -> {
                Text(
                    if (mode == "register") "A verification code was emailed to ${email.trim()}."
                    else "Auto-generated code sent to ${email.trim()}.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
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
                        pending = false
                        scope.launch {
                            runCatching {
                                authRepository.verifyOtp(
                                    email = email.trim(),
                                    code = code,
                                    deviceId = deviceId,
                                    deviceName = deviceName,
                                    displayName = username.trim().takeIf { mode == "register" },
                                )
                            }.onSuccess { onAuthenticated() }.onFailure { e ->
                                when (e) {
                                    is PendingApprovalException -> {
                                        pending = true
                                        error = e.message
                                        phase = "email"
                                        mode = "register"
                                    }
                                    else -> error = e.readable()
                                }
                            }
                            busy = false
                        }
                    },
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Verify & continue") }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = {
                    scope.launch {
                        runCatching {
                            if (mode == "register") authRepository.requestOtpForRegistration(email.trim())
                            else authRepository.requestOtp(email.trim())
                        }.onFailure { error = it.readable() }
                    }
                }) { Text("Resend code") }
            }
        }

        if (pending) {
            Spacer(Modifier.height(14.dp))
            Text(
                "⏳ Pending approval. The admin will review this registration via Telegram; you can sign in once approved.",
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (error != null && !pending) {
            Spacer(Modifier.height(14.dp))
            Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (busy) {
            Spacer(Modifier.height(14.dp))
            CircularProgressIndicator()
        }

        Spacer(Modifier.weight(1f))
        TextButton(onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tiktok.com/@amkyaw.dev1"))) }
        }) { Text("Contact Admin · TikTok @amkyaw.dev1") }
        Spacer(Modifier.height(16.dp))
    }
}

private fun Throwable.readable(): String = when (this) {
    is ApiException -> message ?: "Request failed"
    else -> message ?: "Request failed"
}