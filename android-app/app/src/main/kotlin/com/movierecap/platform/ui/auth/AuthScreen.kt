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
 * Auth: register (username+gmail -> PENDING admin approval, no email/OTP) and
 * login (gmail -> single-use code delivered to the ADMIN bot; user asks the
 * admin for it). A "Connect / Contact Admin" button is on both pages and opens
 * the operator's TikTok.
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

    LaunchedEffect(initialChecking) {
        if (!initialChecking && phase == "checking") phase = "email"
    }

    val openAdmin: () -> Unit = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tiktok.com/@amkyaw.dev1"))) }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = "Movie Render Studio logo", modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(6.dp))
        Text("MOVIE RENDER STUDIO", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text("Edit · Narrate (Myanmar) · Render on-device", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))

        when (phase) {
            "checking" -> CircularProgressIndicator()
            "email" -> {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { mode = "login"; pending = false }, enabled = mode != "login", modifier = Modifier.weight(1f)) { Text("Login") }
                    Button(onClick = { mode = "register"; pending = false }, enabled = mode != "register", modifier = Modifier.weight(1f)) { Text("Register") }
                }

                if (mode == "register") {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("User Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Gmail") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        pending = false
                        scope.launch {
                            if (mode == "register") {
                                runCatching { authRepository.register(email.trim(), username.trim()) }
                                    .onSuccess { pending = true }
                                    .onFailure { e -> error = e.readable() }
                            } else {
                                runCatching { authRepository.requestOtp(email.trim()) }
                                    .onSuccess { code = ""; phase = "code" }
                                    .onFailure { e -> error = e.readable() }
                            }
                            busy = false
                        }
                    },
                    enabled = !busy && email.isNotBlank() && (mode != "register" || username.isNotBlank()),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (mode == "register") "Register" else "Login / Request access code") }

                if (mode == "register") {
                    Spacer(Modifier.height(6.dp))
                    Text("New registrations are approved by an admin first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = openAdmin, modifier = Modifier.fillMaxWidth()) {
                    Text("Connect · Contact Admin (TikTok @amkyaw.dev1)")
                }
            }
            "code" -> {
                Text("A single-use code was sent to the admin. Contact the admin to get it, then enter it below.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, label = { Text("6-digit code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            runCatching { authRepository.verifyLogin(email.trim(), code, deviceId, deviceName) }
                                .onSuccess { onAuthenticated() }
                                .onFailure { e -> error = e.readable() }
                            busy = false
                        }
                    },
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Login") }
                Spacer(Modifier.height(2.dp))
                TextButton(onClick = {
                    scope.launch { runCatching { authRepository.requestOtp(email.trim()) }.onFailure { error = it.readable() } }
                }) { Text("Ask admin for a new code") }
                Spacer(Modifier.height(10.dp))
                Button(onClick = openAdmin, modifier = Modifier.fillMaxWidth()) {
                    Text("Connect · Contact Admin (TikTok @amkyaw.dev1)")
                }
            }
        }

        if (pending) {
            Spacer(Modifier.height(12.dp))
            Text("⏳ Pending approval. The admin will accept your registration via the bot, then you can log in with their code.", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
        } else if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (busy) {
            Spacer(Modifier.height(12.dp))
            CircularProgressIndicator()
        }
        Spacer(Modifier.weight(1f))
    }
}

private fun Throwable.readable(): String = when (this) {
    is ApiException -> message ?: "Request failed"
    is PendingApprovalException -> message ?: "Pending approval"
    else -> buildString {
        append("Request failed (${this@readable.javaClass.simpleName})")
        cause?.message?.let { append(": $it") }
    }
}