package com.resq.emergency.presentation.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.theme.Motion
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.EmergencyContacts
import com.resq.emergency.core.ui.EmptyStateCard
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.core.ui.UserFriendlyStatus
import com.resq.emergency.data.User
import com.resq.emergency.data.llm.ModelStatus
import com.resq.emergency.domain.assistant.Topic

@Composable
fun AssistantScreen(user: User, onOpenSos: () -> Unit, vm: AssistantViewModel = viewModel()) {
    LaunchedEffect(user.id) { vm.bind(user.id) }

    val messages by vm.messages.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val streaming by vm.streaming.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    var showContacts by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val reducedMotion = Motion.reducedMotion()

    LaunchedEffect(messages.size, streaming) {
        val lastIdx = messages.size + (if (streaming != null) 1 else 0) - 1
        if (lastIdx >= 0) listState.animateScrollToItem(lastIdx)
    }

    fun submit() {
        if (input.isBlank() || busy) return
        vm.send(input)
        input = ""
    }

    val statusTone = when (status) {
        ModelStatus.READY -> StatusTone.SAFE
        ModelStatus.LOADING, ModelStatus.GENERATING -> StatusTone.INFO
        ModelStatus.UNAVAILABLE -> StatusTone.NEUTRAL
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = Spacing.m, vertical = Spacing.s)
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        // Compact Header
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        Icons.Rounded.Face,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(8.dp),
                    )
                }
                Column {
                    Text(
                        "Emergency Assistant",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "Offline text guide · Cannot send help",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(UserFriendlyStatus.assistantStatusLabel(status), statusTone)
                if (messages.isNotEmpty()) {
                    IconButton(onClick = { confirmClear = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Clear conversation")
                    }
                }
            }
        }

        if (status == ModelStatus.LOADING || status == ModelStatus.GENERATING) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        // Quick Emergency Actions Strip
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onOpenSos,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(
                    Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = ResQTheme.semantic.danger,
                    modifier = Modifier.size(16.dp),
                )
                Text("  Open SOS")
            }
            OutlinedButton(
                onClick = { showContacts = !showContacts },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(if (showContacts) "  Hide helplines" else "  Helplines")
            }
        }

        AnimatedVisibility(
            visible = showContacts,
            enter = fadeIn(tween(if (reducedMotion) 0 else Motion.FAST_MS)),
            exit = fadeOut(tween(if (reducedMotion) 0 else Motion.FAST_MS)),
        ) {
            EmergencyContacts()
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Chat Stream
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            if (messages.isEmpty() && streaming == null) {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.Face,
                        title = "Offline Disaster Assistant",
                        description = "Works on-device without internet. Ask a question or tap an emergency topic below. Responses are advisory only; call 112 in immediate danger.",
                    )
                }
            }
            items(messages, key = { it.id }) { m ->
                val itemModifier = if (reducedMotion) Modifier else Modifier.animateItem()
                ChatBubble(
                    message = m,
                    modifier = itemModifier,
                )
            }
            streaming?.let { live ->
                item(key = "streaming_bubble") {
                    StreamingBubble(text = live)
                }
            }
        }

        // Quick Emergency Topic Suggestions
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            items(Topic.entries.toList()) { topic ->
                AssistChip(
                    onClick = { vm.send("", topic) },
                    label = { Text(topic.label) },
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        // Text-Only Composer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(MAX_INPUT_CHARS) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Describe the situation…") },
                maxLines = 3,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
            )
            if (busy) {
                FilledIconButton(
                    onClick = { vm.cancel() },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = ResQTheme.semantic.danger,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(Icons.Rounded.Clear, contentDescription = "Stop response")
                }
            } else {
                FilledIconButton(
                    onClick = { submit() },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send question")
                }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Start new conversation?") },
        text = { Text("This clears the saved chat history for your account on this device.") },
        confirmButton = {
            TextButton(onClick = { vm.clearHistory(); confirmClear = false }) { Text("Clear") }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
    )
}

@Composable
private fun ChatBubble(message: UiMessage, modifier: Modifier = Modifier) {
    val cleaned = remember(message.text) { UserFriendlyStatus.cleanAssistantMessage(message.text) }
    val shape = if (message.fromUser) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    }
    val containerColor = when {
        message.fromUser -> ResQTheme.semantic.infoContainer
        message.urgent -> ResQTheme.semantic.dangerContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        message.fromUser -> ResQTheme.semantic.info.copy(alpha = 0.35f)
        message.urgent -> ResQTheme.semantic.danger.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (message.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 330.dp),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(
                    text = cleaned.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!message.fromUser) {
                    val caption = when {
                        cleaned.isFallback -> "Reviewed offline safety guide"
                        cleaned.isAiGenerated -> "Offline assistant · May be imprecise; verify in emergencies"
                        else -> "Offline guidance"
                    }
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (message.call112) {
                        Call112Button()
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingBubble(text: String) {
    val cleaned = UserFriendlyStatus.cleanAssistantMessage(text)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Surface(
            modifier = Modifier.widthIn(max = 330.dp),
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    "Preparing response…",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary,
                )
                if (cleaned.body.isNotEmpty()) {
                    Text(cleaned.body, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
