package com.movierecap.platform.ui.auth

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.movierecap.platform.R
import com.movierecap.platform.auth.AuthRepository
import com.movierecap.platform.auth.PendingApprovalException
import com.movierecap.platform.core.network.ApiException
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.ScreenColumn
import com.movierecap.platform.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * Auth: register (username+gmail -> PENDING admin approval, no email/OTP) and
 * login (gmail -> single-use code delivered to the ADMIN bot; user asks the
 * admin for it). A "Contact admin" link is on both pages and opens the
 * operator's TikTok.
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

    var mode by rememberSaveable { mutableStateOf("login") } // login | register
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var phase by rememberSaveable { mutableStateOf(if (initialChecking) "checking" else "email") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var pending by rememberSaveable { mutableStateOf(false) }
    var busy by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(initialChecking) {
        if (!initialChecking && phase == "checking") phase = "email"
    }

    val openAdmin: () -> Unit = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tiktok.com/@amkyaw.dev1"))) }
    }

    val submit: () -> Unit = {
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
                    .onSuccess { message = "Access code requested. Ask the admin for it, then enter it below." }
                    .onFailure { e -> error = e.readable() }
            }
            busy = false
        }
    }

    AuthContent(
        phase = phase,
        mode = mode,
        username = username,
        email = email,
        code = code,
        busy = busy,
        error = error,
        message = message,
        pending = pending,
        onModeChange = { mode = it; pending = false },
        onUsernameChange = { username = it },
        onEmailChange = { email = it },
        onCodeChange = { code = it.filter(Char::isDigit).take(6) },
        onSubmit = submit,
        onRequestCode = {
            busy = true
            error = null
            scope.launch {
                runCatching { authRepository.requestOtp(email.trim()) }
                    .onSuccess { message = "Access code requested. Ask the admin for it, then enter it below." }
                    .onFailure { e -> error = e.readable() }
                busy = false
            }
        },
        onVerify = {
            busy = true
            error = null
            scope.launch {
                runCatching { authRepository.verifyLogin(email.trim(), code, deviceId, deviceName) }
                    .onSuccess { onAuthenticated() }
                    .onFailure { e -> error = e.readable() }
                busy = false
            }
        },
        onResend = {
            scope.launch { runCatching { authRepository.requestOtp(email.trim()) }.onFailure { error = it.readable() } }
        },
        onContactAdmin = openAdmin,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthContent(
    phase: String,
    mode: String,
    username: String,
    email: String,
    code: String,
    busy: Boolean,
    error: String?,
    message: String?,
    pending: Boolean,
    onModeChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onRequestCode: () -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onContactAdmin: () -> Unit,
) {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // Auth-only artwork behind the form, dimmed so labels stay readable.
            Image(
                painter = painterResource(R.drawable.auth_background),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f)),
            )
        ScreenColumn(
            modifier = Modifier.imePadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = "Movie Render Studio logo",
                modifier = Modifier.size(72.dp),
            )
            Text(
                "MOVIE RENDER STUDIO",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Text(
                "Edit · Narrate (Myanmar) · Render on-device",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )

            when (phase) {
                "checking" -> CircularProgressIndicator()
                else -> {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = mode == "login",
                            onClick = { onModeChange("login") },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) { Text("Login") }
                        SegmentedButton(
                            selected = mode == "register",
                            onClick = { onModeChange("register") },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) { Text("Register") }
                    }

                    if (mode == "register") {
                        OutlinedTextField(
                            value = username,
                            onValueChange = onUsernameChange,
                            label = { Text("User Name") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = onEmailChange,
                        label = { Text("Gmail") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = if (mode == "login") ImeAction.Next else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (mode == "register" && !busy && email.isNotBlank() && username.isNotBlank()) onSubmit()
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (mode == "login") {
                        // The 6-digit code is entered on the login screen itself,
                        // so there is no second step to find.
                        OutlinedTextField(
                            value = code,
                            onValueChange = onCodeChange,
                            label = { Text("6-digit code from admin") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (!busy && code.length == 6) onVerify() },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = onVerify,
                            enabled = !busy && code.length == 6,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Login")
                            }
                        }
                        TextButton(
                            onClick = onRequestCode,
                            enabled = !busy && email.isNotBlank(),
                        ) { Text("Send / resend access code") }
                    } else {
                        Button(
                            onClick = onSubmit,
                            enabled = !busy && email.isNotBlank() && username.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Register")
                            }
                        }
                        Text(
                            "New registrations are approved by an admin first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (message != null) {
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (pending) {
                Text(
                    "Pending approval. The admin will accept your registration via the bot, then you can log in with their code.",
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (error != null) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            // Single call-to-action instead of exposing the admin link text.
            OutlinedButton(
                onClick = onContactAdmin,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Click to connect") }
        }
        }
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

@Preview(name = "Auth 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun AuthLightPreview() {
    MovieRecapTheme(darkTheme = false) {
        AuthContent(
            phase = "email", mode = "login", username = "", email = "user@gmail.com", code = "",
            busy = false, error = null, message = null, pending = false,
            onModeChange = {}, onUsernameChange = {}, onEmailChange = {}, onCodeChange = {},
            onSubmit = {}, onRequestCode = {}, onVerify = {}, onResend = {}, onContactAdmin = {},
        )
    }
}

@Preview(name = "Auth 411x891 dark fontScale 1.5", widthDp = 411, heightDp = 891, fontScale = 1.5f, showBackground = true)
@Composable
private fun AuthDarkLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) {
        AuthContent(
            phase = "email", mode = "register", username = "Mg Mg", email = "user@gmail.com", code = "",
            busy = false, error = null, message = null, pending = false,
            onModeChange = {}, onUsernameChange = {}, onEmailChange = {}, onCodeChange = {},
            onSubmit = {}, onRequestCode = {}, onVerify = {}, onResend = {}, onContactAdmin = {},
        )
    }
}

@Preview(name = "Auth login+code 360x640 dark", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun AuthCodePreview() {
    MovieRecapTheme(darkTheme = true) {
        AuthContent(
            phase = "email", mode = "login", username = "", email = "user@gmail.com", code = "123456",
            busy = false, error = null, message = null, pending = false,
            onModeChange = {}, onUsernameChange = {}, onEmailChange = {}, onCodeChange = {},
            onSubmit = {}, onRequestCode = {}, onVerify = {}, onResend = {}, onContactAdmin = {},
        )
    }
}
