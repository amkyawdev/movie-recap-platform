package com.movierecap.platform.editor.autorecap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.editor.livepreview.LivePreviewScreen
import kotlinx.coroutines.launch

/**
 * Auto-recap screen: starts the AI recap job, shows progress, then offers the
 * WebGL live preview of the assembled timeline before final export.
 */
@Composable
fun AutoRecapScreen(container: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val controller = androidx.compose.runtime.remember {
        AutoRecapController(container.aiClient, container.previewTimelineRepository, scope)
    }
    val job by controller.job.collectAsState()
    val busy by controller.busy.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedButton(onClick = onBack) { Text("← Back") }
        Text("Auto recap (AI pipeline)", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Pipeline: import → extract audio → Whisper transcription → mT5 script → frame/scene analysis → XTTS-v2 narration → assemble → native MP4 export.",
            style = MaterialTheme.typography.bodySmall,
        )

        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Status: ${job?.status ?: "queued"} · stage ${job?.stage ?: "import"} · ${job?.progress ?: 0}%", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { controller.cancel() }) { Text("Cancel job") }
            }
        } else {
            Button(
                onClick = { controller.start() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start recap") }
        }

        if (job?.status == "completed") {
            Spacer(Modifier.height(8.dp))
            LivePreviewScreen(repo = container.previewTimelineRepository)
        }
    }
}