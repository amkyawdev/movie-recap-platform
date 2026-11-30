package com.movierecap.platform.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.movierecap.platform.ui.theme.ScreenColumn
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton

/**
 * Shown instead of the app shell when the dependency container fails to build.
 * Previously that failure killed the process ("keeps stopping") with no way to
 * see why; now the message is on screen, copyable, and also written to the
 * crash log that Settings → About can share.
 */
@Composable
fun StartupErrorScreen(
    error: Throwable?,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val details = buildString {
        appendLine(error?.toString() ?: "Unknown startup error")
        appendLine()
        append(error?.stackTraceToString().orEmpty())
    }
    ScreenColumn(
        contentPadding = PaddingValues(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text("Startup failed", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.error)
        Text(
            "The app could not start. Copy the details below and send them to the developer, then tap Try again.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            details,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ToolButton(
            label = "Copy details",
            onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("startup error", details))
            },
            modifier = Modifier.fillMaxWidth(),
            primary = true,
        )
        ToolButton("Try again", onClick = onRetry, modifier = Modifier.fillMaxWidth())
    }
}
