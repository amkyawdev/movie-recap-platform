package com.movierecap.platform.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.movierecap.platform.ui.theme.ScreenColumn
import com.movierecap.platform.ui.theme.Spacing
import com.movierecap.platform.ui.theme.ToolButton

/**
 * Shown instead of the app shell when something fails before the UI is usable
 * (container construction, a previous crash, a composition error). The message
 * is on screen and copyable, so a device-only failure can be reported without
 * adb — "keeps stopping" used to hide this completely.
 */
@Composable
fun StartupErrorScreen(
    title: String,
    details: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    ScreenColumn(
        contentPadding = PaddingValues(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.error)
        Text(
            "Copy the details below and send them to the developer, then try again.",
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
        ToolButton(primaryLabel, onClick = onPrimary, modifier = Modifier.fillMaxWidth())
        if (secondaryLabel != null && onSecondary != null) {
            ToolButton(secondaryLabel, onClick = onSecondary, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Human-readable text for a throwable (message + stack trace). */
fun Throwable.toDetails(): String = buildString {
    appendLine(toString())
    appendLine()
    append(stackTraceToString())
}
