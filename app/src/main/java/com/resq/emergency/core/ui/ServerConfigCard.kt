package com.resq.emergency.core.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.theme.Spacing
import kotlinx.coroutines.launch

@Composable
fun ServerConfigCard(onSaved: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as ResQApplication
    val savedUrl by app.serverConfig.baseUrl.collectAsStateWithLifecycle()
    var input by remember(savedUrl) { mutableStateOf(savedUrl) }
    var testing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    InfoCard(
        "Backend Server URL",
        "Active: $savedUrl\nUse your Cloudflare Quick Tunnel (https://...trycloudflare.com/) for remote mobile/Wi-Fi networks, or your local Wi-Fi IP (http://192.168.x.x:8000/).",
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                statusMessage = null
                isError = false
            },
            label = { Text("Server URL") },
            placeholder = { Text("https://xxxx.trycloudflare.com/") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        statusMessage?.let {
            Text(
                it,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Button(
                enabled = !testing,
                onClick = {
                    app.serverConfig.save(input).fold(
                        onSuccess = { url ->
                            input = url
                            app.resetReachable()
                            isError = false
                            statusMessage = "Saved backend URL."
                            scope.launch { app.sync() }
                            onSaved()
                        },
                        onFailure = { err ->
                            isError = true
                            statusMessage = err.message ?: "Invalid URL."
                        },
                    )
                },
            ) { Text("Save URL") }

            OutlinedButton(
                enabled = !testing,
                onClick = {
                    testing = true
                    statusMessage = null
                    scope.launch {
                        app.serverConfig.testConnection(input).fold(
                            onSuccess = { ok ->
                                isError = false
                                statusMessage = ok
                            },
                            onFailure = { err ->
                                isError = true
                                statusMessage = err.message ?: "Cannot reach server."
                            },
                        )
                        testing = false
                    }
                },
            ) { Text("Test") }

            TextButton(
                enabled = !testing && savedUrl != app.serverConfig.defaultBaseUrl(),
                onClick = {
                    val def = app.serverConfig.reset()
                    input = def
                    app.resetReachable()
                    isError = false
                    statusMessage = "Reset to built-in default URL."
                    scope.launch { app.sync() }
                    onSaved()
                },
            ) { Text("Default") }
        }
    }
}

