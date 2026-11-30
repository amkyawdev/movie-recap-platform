package com.movierecap.platform.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import com.movierecap.platform.R
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.ui.editor.EditorScreen
import com.movierecap.platform.ui.render.RenderScreen
import com.movierecap.platform.ui.settings.SettingsScreen
import com.movierecap.platform.ui.tts.TtsScreen

/**
 * Mobile tabbed shell: bottom navigation bar with Editor / TTS / Render /
 * Settings. Each is a tab you can reach with one thumb tap.
 *
 * The selected tab is [rememberSaveable] so it survives rotation, process death
 * and trips to sub-screens (Account) that temporarily replace the shell.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(
    container: AppContainer,
    onOpenAccount: () -> Unit,
    onOpenResources: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = MainTab.entries

    // System Back returns to the first tab before it leaves the app.
    BackHandler(enabled = tab != 0) { tab = 0 }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(tabs[tab].titleRes), style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(stringResource(item.titleRes)) },
                    )
                }
            }
        },
        containerColor = Color.Transparent,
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
                else -> SettingsScreen(
                    container = container,
                    onBack = { tab = 0 },
                    onOpenAccount = onOpenAccount,
                    onOpenResources = onOpenResources,
                )
            }
        }
    }
}

private enum class MainTab(@StringRes val titleRes: Int, val icon: ImageVector) {
    EDIT(R.string.nav_edit, Icons.Filled.Movie),
    TTS(R.string.nav_tts, Icons.Filled.RecordVoiceOver),
    RENDER(R.string.nav_render, Icons.Filled.VideoLibrary),
    SETTINGS(R.string.nav_settings, Icons.Filled.Settings),
}
