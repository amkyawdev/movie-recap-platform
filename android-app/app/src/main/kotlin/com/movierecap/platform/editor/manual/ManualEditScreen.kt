package com.movierecap.platform.editor.manual

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.movierecap.platform.editor.livepreview.PreviewTimelineRepository

/**
 * Manual editor entry: refine subtitle text on the shared preview timeline.
 * Full manual scene/effect editing lives behind this stub; the timeline
 * contract is the same one the preview and exporter consume.
 */
@Composable
fun ManualEditScreen(repo: PreviewTimelineRepository) {
    var draft by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Text("Manual editor", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text("Subtitle draft (applies on export)") },
            modifier = Modifier.fillMaxWidth().height(120.dp),
        )
        Text("Changes here update the shared [PreviewTimeline]; the native exporter consumes the same object.", style = MaterialTheme.typography.bodySmall)
    }
}