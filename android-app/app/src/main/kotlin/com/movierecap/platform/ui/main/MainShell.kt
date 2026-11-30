package com.movierecap.platform.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.ui.editor.EditorScreen
import com.movierecap.platform.ui.render.RenderScreen
import com.movierecap.platform.ui.settings.SettingsScreen
import com.movierecap.platform.ui.tts.TtsScreen

/**
 * Mobile tabbed shell: bottom navigation bar with Editor / TTS / Render /
 * Settings. Replaces navigating through many separate router pages — each is a
 * tab you can reach with one thumb tap.
 */
@Composable
fun MainShell(
    container: AppContainer,
    onOpenAccount: () -> Unit,
) {
    var tab by remember { mutableStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Text("🎬") }, label = { Text("Edit") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Text("🗣️") }, label = { Text("TTS") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Text("🎞️") }, label = { Text("Render") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Text("⚙️") }, label = { Text("Settings") })
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> EditorScreen(
                    container = container,
                    onBack = { tab = 0 },
                    onRender = { tab = 2 },
                )
                1 -> TtsScreen(container = container, onBack = { tab = 0 })
                2 -> RenderScreen(container = container, initialProjectId = null, onBack = { tab = 0 })
                else -> SettingsScreen(container = container, onBack = { tab = 0 }, onOpenAccount = onOpenAccount)
            }
        }
    }
}