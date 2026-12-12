package com.resq.emergency.presentation.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.R
import com.resq.emergency.core.ui.*

@Composable
fun HomeScreen(onOpenShelters: () -> Unit, viewModel: HomeViewModel = viewModel()) {
    val online by viewModel.isOnline.collectAsStateWithLifecycle()
    val health by viewModel.backendHealth.collectAsStateWithLifecycle()
    val baseUrl by viewModel.serverBaseUrl.collectAsStateWithLifecycle()
    val checking by viewModel.isChecking.collectAsStateWithLifecycle()

    val statusDot = when {
        health?.connected == true -> "● Backend connected"
        online == false && health?.connected != true -> "○ No internet connection"
        health?.connected == false -> "○ Server unreachable"
        else -> "Checking server health…"
    }
    val statusBody = when {
        health?.connected == true ->
            "${health!!.summary}\nServer: $baseUrl"
        health?.connected == false ->
            "${health!!.errorDetail ?: health!!.summary}\nServer: $baseUrl"
        online == false ->
            "Device reports no validated internet connection. Offline AI, SMS SOS, and saved data remain available.\nServer: $baseUrl"
        else ->
            "Checking live backend health at $baseUrl…"
    }

    ScreenColumn("ResQ") {
        Text("Welcome. " + stringResource(R.string.app_description))
        Text(
            statusDot,
            style = MaterialTheme.typography.labelLarge,
            color = if (health?.connected == false || online == false) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
        )
        EmergencyContacts()
        InfoCard("Server & alert status", statusBody)
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(
            onClick = { viewModel.retryConnection() },
            enabled = !checking,
        ) {
            Text(if (checking) "Checking server…" else "Retry connection")
        }
        Text("Quick actions", style = MaterialTheme.typography.titleMedium)
        UnavailableButton("Report road hazard (unavailable)")
        UnavailableButton("Find safe route (unavailable)")
        Button(onClick = onOpenShelters) { Text("Shelter directory") }
    }
}
