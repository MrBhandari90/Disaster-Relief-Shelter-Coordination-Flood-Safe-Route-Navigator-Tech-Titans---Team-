package com.resq.emergency.core.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.resq.emergency.R
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing

enum class StatusTone { DANGER, SAFE, WARNING, INFO, NEUTRAL }

data class TonePalette(
    val accent: Color,
    val container: Color,
    val onContainer: Color,
    val icon: ImageVector,
)

@Composable
fun StatusTone.palette(): TonePalette {
    val s = ResQTheme.semantic
    return when (this) {
        StatusTone.DANGER -> TonePalette(s.danger, s.dangerContainer, s.onDangerContainer, Icons.Rounded.Warning)
        StatusTone.SAFE -> TonePalette(s.safe, s.safeContainer, s.onSafeContainer, Icons.Rounded.CheckCircle)
        StatusTone.WARNING -> TonePalette(s.warning, s.warningContainer, s.onWarningContainer, Icons.Rounded.Warning)
        StatusTone.INFO -> TonePalette(s.info, s.infoContainer, s.onInfoContainer, Icons.Rounded.Info)
        StatusTone.NEUTRAL -> TonePalette(s.neutral, s.neutralContainer, s.onNeutralContainer, Icons.Rounded.Clear)
    }
}

@Composable
fun ResQBrandMark(size: Dp = 36.dp, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.size(size),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_launcher),
            contentDescription = "ResQ emblem",
            modifier = Modifier.padding(4.dp).fillMaxSize(),
        )
    }
}

@Composable
fun StatusBadge(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = tone.palette().icon,
) {
    val palette = tone.palette()
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = palette.container,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.s, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = palette.onContainer,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun ScreenColumn(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

@Composable
fun ResQSurfaceCard(
    modifier: Modifier = Modifier,
    tone: StatusTone? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val border = tone?.let { BorderStroke(1.dp, it.palette().accent.copy(alpha = 0.45f)) }
        ?: BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val bg = MaterialTheme.colorScheme.surface
    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = bg),
        border = border,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            Modifier.padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            content = content,
        )
    }
}

@Composable
fun InfoCard(
    title: String,
    body: String,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    ResQSurfaceCard {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (body.isNotBlank()) {
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@Composable
fun StateBanner(
    tone: StatusTone,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val palette = tone.palette()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.container,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.padding(Spacing.m),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            Icon(
                imageVector = palette.icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(20.dp).padding(top = 2.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = palette.onContainer)
                Text(message, style = MaterialTheme.typography.bodySmall, color = palette.onContainer)
                if (actionLabel != null && onAction != null) {
                    Spacer(Modifier.height(2.dp))
                    OutlinedButton(
                        onClick = onAction,
                        modifier = Modifier.heightIn(min = 48.dp),
                        border = BorderStroke(1.dp, palette.accent),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.onContainer),
                    ) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    ResQSurfaceCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Spacing.s).size(22.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(Spacing.s))
            Button(onClick = onAction, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun UnavailableButton(label: String, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = {},
        enabled = false,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(label) }
}
