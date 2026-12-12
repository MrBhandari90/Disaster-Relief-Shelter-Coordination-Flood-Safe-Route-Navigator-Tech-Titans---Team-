package com.resq.emergency.presentation.home

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.R
import com.resq.emergency.core.ui.*

@Composable
fun HomeScreen(onOpenShelters: () -> Unit, viewModel: HomeViewModel = viewModel()) {
    val online by viewModel.isOnline.collectAsStateWithLifecycle()
    ScreenColumn("ResQ") {
        Text("Welcome. " + stringResource(R.string.app_description))
        Text(
            when (online) { true -> "● Online"; false -> "○ Offline"; null -> "Checking connection…" },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        EmergencyContacts()
        InfoCard("Emergency status", "Not connected. ResQ cannot show live alerts yet.")
        Text("Quick actions", style = MaterialTheme.typography.titleMedium)
        UnavailableButton("Report road hazard (unavailable)")
        UnavailableButton("Find safe route (unavailable)")
        Button(onClick = onOpenShelters) { Text("Shelter directory") }
    }
}
