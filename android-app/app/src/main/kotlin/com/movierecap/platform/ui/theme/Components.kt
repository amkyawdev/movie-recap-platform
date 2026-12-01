package com.movierecap.platform.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.movierecap.platform.R

/** Consistent 4/8/12/16/24 spacing scale. */
object Spacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
}

/** Minimum interactive size required by the accessibility guidelines. */
val MinTouchTarget: Dp = 48.dp

/**
 * Full-screen, vertically scrollable column. Content that is shorter than the
 * viewport is still laid out at viewport height (so `Arrangement.Center` works)
 * and taller content scrolls instead of being clipped.
 */
@Composable
fun ScreenColumn(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(Spacing.md),
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Unbounded parents (e.g. a scrollable host) would make heightIn(min =
        // Infinity) throw, so only use the viewport height when it is bounded.
        val minHeight = if (constraints.hasBoundedHeight) maxHeight else 0.dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
    }
}

/** Glassmorphism surface: translucent fill + hairline highlight border. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color.White.copy(alpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.07f else 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
            .padding(Spacing.md),
        content = content,
    )
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm), content = content)
    }
}

/**
 * Shared toolbar button. Keeps the Material 3 48dp touch target while staying
 * visually compact, so it is safe inside dense tool rows and in dialogs.
 */
@Composable
fun ToolButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    icon: ImageVector? = null,
) {
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    val m = modifier.minimumInteractiveComponentSize()
    if (primary) {
        Button(onClick = onClick, enabled = enabled, modifier = m, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), content = content)
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = m, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), content = content)
    }
}

/** Icon-only toolbar button with a required accessibility label. */
@Composable
fun IconToolButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    val m = modifier
        .minimumInteractiveComponentSize()
        .semantics { this.contentDescription = contentDescription }
    if (primary) {
        Button(onClick = onClick, enabled = enabled, modifier = m, contentPadding = PaddingValues(Spacing.md)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = m, contentPadding = PaddingValues(Spacing.md)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Subtitle timing control: shifts the cue by a fixed amount. Replaces the
 * cryptic "−.5 / +.5 / −5 / +5" buttons with labelled, 48dp targets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeShiftStepper(
    onShift: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.editor_subtitle_shift_timing), style = MaterialTheme.typography.labelMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            ToolButton("−5 s", onClick = { onShift(-5_000) })
            ToolButton("−0.5 s", onClick = { onShift(-500) })
            ToolButton("+0.5 s", onClick = { onShift(500) })
            ToolButton("+5 s", onClick = { onShift(5_000) })
        }
    }
}

@Composable
fun EmptyState(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = Spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            ToolButton(actionLabel, onClick = onAction)
        }
    }
}
