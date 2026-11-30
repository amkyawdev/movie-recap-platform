package com.movierecap.platform.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.movierecap.platform.ui.navigation.Screen

@Composable
fun HomeScreen(
    onNavigate: (Screen) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text("Movie Render Studio", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Edit · Narrate (Myanmar) · Render on-device", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { NavRow("🎬  Movie Editor", "Import, timeline, subtitles, trim") { onNavigate(Screen.EDITOR) } }
            item { NavRow("🗣️  TTS Generator", "Myanmar voice → audio → timeline") { onNavigate(Screen.TTS) } }
            item { NavRow("🎞️  Render & History", "Native Media3 MP4 export") { onNavigate(Screen.RENDER) } }
            item { NavRow("⚙️  Settings", "Theme, language, providers") { onNavigate(Screen.SETTINGS) } }
            item { NavRow("🤖  Auto recap (AI)", "Transcribe → script → narrate") { onNavigate(Screen.AUTORECAP) } }
            item { NavRow("👤  Account & Telegram", "Sessions, link, sign out") { onNavigate(Screen.ACCOUNT) } }
        }
    }
}

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}