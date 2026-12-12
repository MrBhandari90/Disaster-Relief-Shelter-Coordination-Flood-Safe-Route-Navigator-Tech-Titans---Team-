package com.resq.emergency.presentation.hazards

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.InfoCard
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.data.Hazard
import com.resq.emergency.data.sos.Delivery
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_COARSE_LOCATION,
    Manifest.permission.ACCESS_FINE_LOCATION,
)

private fun utc(value: String) = value.take(16).replace('T', ' ') + " UTC"

fun Hazard.details(): String = listOfNotNull(
    "${severityLabel(severity)} severity · ${statusLabel(status)}",
    description,
    "Reported: ${utc(createdAt)}",
    if (status == "VERIFIED") expiresAt?.let { "Verified information valid until: ${utc(it)}" } else null,
    reviewReason?.let { "Reviewer note: $it" },
).joinToString("\n")

@Composable
fun HazardReportScreen(viewModel: HazardViewModel, onPickOnMap: () -> Unit) {
    val context = LocalContext.current
    val form by viewModel.form.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val queued by viewModel.queued.collectAsStateWithLifecycle()
    var askLocation by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadHistory() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            denied = false
            viewModel.useCurrentLocation()
        } else {
            denied = true
            viewModel.fail("Precise location permission was denied. You can still choose the position on the map.")
        }
    }

    ScreenColumn("Report a hazard") {
        Text(
            "Reports are reviewed before they are used for routing. In an emergency, call your local " +
                "emergency number: this form does not alert responders.",
            style = MaterialTheme.typography.bodyMedium,
        )

        form.result?.let { InfoCard("Your report", it) }

        Text("Category", style = MaterialTheme.typography.titleMedium)
        Chips(CATEGORIES, form.category, viewModel::setCategory)
        Text("Severity", style = MaterialTheme.typography.titleMedium)
        Chips(SEVERITIES, form.severity, viewModel::setSeverity)

        val tooLong = form.descriptionLength > MAX_DESCRIPTION
        OutlinedTextField(
            value = form.description,
            onValueChange = viewModel::setDescription,
            label = { Text("Description") },
            isError = tooLong || (form.description.isNotEmpty() && !form.descriptionValid),
            supportingText = {
                Text(
                    when {
                        tooLong -> "Too long: ${form.descriptionLength}/$MAX_DESCRIPTION characters."
                        form.description.isNotEmpty() && !form.descriptionValid ->
                            "Enter at least $MIN_DESCRIPTION characters."
                        else -> "${form.descriptionLength}/$MAX_DESCRIPTION. Do not include personal details."
                    },
                )
            },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Location", style = MaterialTheme.typography.titleMedium)
        val place = form.place
        Text(
            when {
                form.locating -> "Finding your location…"
                place == null -> "No location chosen yet."
                place.fromGps -> "Your current location" +
                    (place.accuracyM?.let { " (within about $it m)" } ?: "") + ": " +
                    String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude)
                else -> "Pin placed on the map: " + String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            OutlinedButton(enabled = !form.locating && !form.submitting, onClick = {
                val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                if (fine) viewModel.useCurrentLocation() else askLocation = true
            }) { Text("Use my location") }
            OutlinedButton(enabled = !form.submitting, onClick = {
                viewModel.startPin()
                onPickOnMap()
            }) { Text("Choose on map") }
        }
        if (form.locating) LinearProgressIndicator(Modifier.fillMaxWidth())

        form.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Button(enabled = form.canSubmit, onClick = viewModel::submit, modifier = Modifier.fillMaxWidth()) {
            Text(if (form.submitting) "Submitting…" else "Submit report")
        }
        if (form.submitting) LinearProgressIndicator(Modifier.fillMaxWidth())

        val unsent = queued.filter { it.delivery != Delivery.RECEIVED }
        if (unsent.isNotEmpty()) Text("Not yet received (${unsent.size})", style = MaterialTheme.typography.titleMedium)
        unsent.forEach { item ->
            InfoCard(
                categoryLabel(item.category) + " · " +
                    if (item.delivery == Delivery.FAILED) "Refused by server" else "Saved locally — not sent",
                listOfNotNull(
                    item.description,
                    "Observed: " + DateFormat.getDateTimeInstance().format(Date(item.observedAtMs)),
                    item.lastError?.let { "Last attempt: $it" },
                ).joinToString("\n"),
            )
            OutlinedButton(onClick = { viewModel.retry(item.id) }) { Text("Retry now") }
        }

        HorizontalDivider()
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Your reports", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = viewModel::loadHistory, enabled = !history.loading) { Text("Refresh") }
        }
        if (history.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        history.error?.let { Text("Could not load your reports. $it", color = MaterialTheme.colorScheme.error) }
        if (history.loaded && history.items.isEmpty() && history.error == null) Text("You have not submitted any reports.")
        history.items.forEach { InfoCard(categoryLabel(it.category), it.details()) }
    }

    if (askLocation) AlertDialog(
        onDismissRequest = { askLocation = false },
        title = { Text("Use your location?") },
        text = { Text("Your precise location is used once, to place this report, and is sent to the ResQ server only when you submit it.") },
        confirmButton = { TextButton(onClick = { askLocation = false; permission.launch(LOCATION_PERMISSIONS) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { askLocation = false }) { Text("Not now") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(options: List<Pair<String, String>>, selected: String?, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}
