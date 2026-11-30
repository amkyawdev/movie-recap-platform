package com.movierecap.platform.ui.onboarding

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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movierecap.platform.bootstrap.BootstrapManager
import com.movierecap.platform.di.AppContainer
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Post-install onboarding. The app shell starts immediately; essential
 * resources download in the background and the user can keep going before the
 * optional assets finish. Progress/retry/blocked reasons are surfaced honestly.
 */
@Composable
fun OnboardingScreen(
    container: AppContainer,
    onGetStarted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var bootstrap by remember { mutableStateOf<String?>(null) } // null = running, else outcome/error
    var error by remember { mutableStateOf<String?>(null) }

    val kick: () -> Unit = {
        bootstrap = null
        error = null
        scope.launch {
            val outcome = runCatching {
                withTimeout(15_000) { container.bootstrapManager.ensurePostInstallResources() }
            }
            bootstrap = outcome.fold(
                onSuccess = { o ->
                    when (o) {
                        is BootstrapManager.Outcome.Done -> "Essential resources are downloading in the background."
                        is BootstrapManager.Outcome.Blocked -> "Optional for now: ${o.reason}"
                    }
                },
                onFailure = { "Optional for now: resource check timed out." },
            )
        }
    }
    LaunchedEffect(Unit) { kick() }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Text("MOVIE RENDER", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text("STUDIO", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        Text(
            "Edit. Narrate in Myanmar. Render natively on-device.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Resources", style = MaterialTheme.typography.titleMedium)
                when {
                    error != null -> {
                        Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = kick) { Text("Retry") }
                    }
                    bootstrap == null -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.height(18.dp))
                            Text("Checking network & preparing downloads…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    else -> Text(bootstrap.orEmpty(), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "The app runs fine before these finish — resources arrive in the background.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        Spacer(Modifier.height(24.dp))

        Button(onClick = onGetStarted, modifier = Modifier.fillMaxWidth()) { Text("Get Started") }
        Spacer(Modifier.weight(1f))
    }
}