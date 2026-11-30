package com.movierecap.platform.ui.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.movierecap.platform.R
import com.movierecap.platform.di.AppContainer
import com.movierecap.platform.ui.theme.MovieRecapTheme
import com.movierecap.platform.ui.theme.ScreenColumn
import com.movierecap.platform.ui.theme.Spacing

/**
 * Post-install onboarding. Fast startup: the app shell is ready immediately;
 * there are no mandatory resource downloads.
 */
@Composable
fun OnboardingScreen(
    container: AppContainer,
    onGetStarted: () -> Unit,
) {
    OnboardingContent(onGetStarted = onGetStarted)
}

@Composable
fun OnboardingContent(onGetStarted: () -> Unit) {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Surface(
            color = MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
        ScreenColumn(
            modifier = Modifier,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(Spacing.xl))
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = "Movie Render Studio logo",
                modifier = Modifier.size(96.dp),
            )
            Text(
                "MOVIE RENDER STUDIO",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Text(
                "Edit. Narrate in Myanmar. Render natively on-device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.lg))
            Button(onClick = onGetStarted, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Get Started", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(Spacing.xl))
        }
        }
    }
}

@Preview(name = "Onboarding 360x640 light", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun OnboardingLightPreview() {
    MovieRecapTheme(darkTheme = false) { OnboardingContent(onGetStarted = {}) }
}

@Preview(name = "Onboarding 411x891 dark", widthDp = 411, heightDp = 891, showBackground = true)
@Composable
private fun OnboardingDarkPreview() {
    MovieRecapTheme(darkTheme = true) { OnboardingContent(onGetStarted = {}) }
}

@Preview(name = "Onboarding fontScale 1.5", widthDp = 360, heightDp = 640, fontScale = 1.5f, showBackground = true)
@Composable
private fun OnboardingLargeFontPreview() {
    MovieRecapTheme(darkTheme = true) { OnboardingContent(onGetStarted = {}) }
}
