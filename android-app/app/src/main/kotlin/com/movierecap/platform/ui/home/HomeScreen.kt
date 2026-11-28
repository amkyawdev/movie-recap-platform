package com.movierecap.platform.ui.home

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.movierecap.platform.ui.navigation.Screen

@Composable
fun HomeScreen(
    onNavigate: (Screen) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Movie Recap", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Generate AI movie recaps: import → transcribe → script → scenes → narrate → export.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { onNavigate(Screen.AUTORECAP) }, modifier = Modifier.fillMaxWidth()) {
                    Text("New auto recap (AI pipeline)")
                }
                OutlinedButton(onClick = { onNavigate(Screen.RESOURCES) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Resource downloads")
                }
                OutlinedButton(onClick = { onNavigate(Screen.ACCOUNT) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Account & Telegram")
                }
            }
        }

        Text("Manual editor and live preview are reachable from the auto-recap flow.", style = MaterialTheme.typography.bodySmall)
    }
}