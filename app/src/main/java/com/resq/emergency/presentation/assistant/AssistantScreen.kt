package com.resq.emergency.presentation.assistant

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.EmergencyContacts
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
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }

    fun submit() {
        if (input.isBlank() || busy) return
        vm.send(input)
        input = ""
    }

    Column(Modifier.fillMaxSize().padding(Spacing.m).imePadding(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Text("Assistant", style = MaterialTheme.typography.headlineMedium)

        Text(status.label, style = MaterialTheme.typography.titleMedium)
        Text("Runs on this phone. AI answers can be wrong and cannot send help. Use SOS or call 112.",
            style = MaterialTheme.typography.bodySmall)
        if (status == ModelStatus.LOADING) LinearProgressIndicator(Modifier.fillMaxWidth())

        Call112Button()
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onOpenSos) { Text("Open SOS") }
            TextButton(onClick = { showContacts = !showContacts }) { Text(if (showContacts) "Hide contacts" else "Emergency contacts") }
        }
        if (showContacts) EmergencyContacts()

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (messages.isEmpty()) item {
                Text(
                    "Ask a question or tap a topic.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(messages, key = { it.id }) { m ->
                Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
                    Card(
                        Modifier.widthIn(max = 340.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                m.fromUser -> MaterialTheme.colorScheme.primaryContainer
                                m.urgent -> MaterialTheme.colorScheme.errorContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                        ),
                    ) {
                        Column(Modifier.padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(m.text, style = MaterialTheme.typography.bodyMedium)
                            if (!m.fromUser) {
                                if (m.call112) Call112Button()
                            }
                        }
                    }
                }
            }
            streaming?.let { item { Text("AI-generated (may be wrong)\n\n$it") } }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            items(Topic.entries.toList()) { topic ->
                AssistChip(onClick = { vm.send("", topic) }, label = { Text(topic.label) }, enabled = !busy)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(MAX_INPUT_CHARS) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Describe what is happening") },
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
            )
            if (busy) Button(onClick = { vm.cancel() }) { Text("Stop") }
            else Button(onClick = { submit() }, enabled = input.isNotBlank()) { Text("Send") }
        }
        if (messages.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("New conversation") }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear chat history?") },
        text = { Text("This deletes the saved conversation for this account on this phone.") },
        confirmButton = { TextButton(onClick = { vm.clearHistory(); confirmClear = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
    )
}
