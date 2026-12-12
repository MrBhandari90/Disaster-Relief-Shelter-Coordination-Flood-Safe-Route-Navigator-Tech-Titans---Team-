package com.resq.emergency.presentation.hazards

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.EmptyStateCard
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.core.ui.SectionHeader
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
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
    if (status == "VERIFIED") expiresAt?.let { "Verified until: ${utc(it)}" } else null,
    reviewReason?.let { "Note: $it" },
).joinToString("\n")

private fun hazardStatusTone(status: String): StatusTone = when (status) {
    "VERIFIED" -> StatusTone.DANGER
    "PENDING" -> StatusTone.WARNING
    else -> StatusTone.NEUTRAL
}

@Composable
fun HazardReportScreen(viewModel: HazardViewModel, onPickOnMap: () -> Unit) {
    val context = LocalContext.current
    val form by viewModel.form.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val queued by viewModel.queued.collectAsStateWithLifecycle()
    var askLocation by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadHistory() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.useCurrentLocation()
        } else {
            viewModel.fail("Precise location permission was denied. You can still choose the position on the map.")
        }
    }

    ScreenColumn("Report a Hazard") {
        StateBanner(
            tone = StatusTone.INFO,
            title = "Reviewed before routing",
            message = "Hazard reports are verified before affecting routes. In immediate danger, use SOS or call 112.",
        )

        form.result?.let {
            StateBanner(tone = StatusTone.SAFE, title = "Report submitted", message = it)
        }

        ResQSurfaceCard {
            Text("Hazard Type", style = MaterialTheme.typography.titleMedium)
            Chips(CATEGORIES, form.category, viewModel::setCategory)

            Text("Severity", style = MaterialTheme.typography.titleMedium)
            Chips(SEVERITIES, form.severity, viewModel::setSeverity)

            val tooLong = form.descriptionLength > MAX_DESCRIPTION
            OutlinedTextField(
                value = form.description,
                onValueChange = viewModel::setDescription,
                label = { Text("What did you observe?") },
                isError = tooLong || (form.description.isNotEmpty() && !form.descriptionValid),
                supportingText = {
                    Text(
                        when {
                            tooLong -> "Too long: ${form.descriptionLength}/$MAX_DESCRIPTION characters."
                            form.description.isNotEmpty() && !form.descriptionValid ->
                                "Enter at least $MIN_DESCRIPTION characters."
                            else -> "${form.descriptionLength}/$MAX_DESCRIPTION characters. Avoid personal info."
                        },
                    )
                },
                minLines = 3,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        ResQSurfaceCard {
            Text("Hazard Location", style = MaterialTheme.typography.titleMedium)
            val place = form.place
            Text(
                when {
                    form.locating -> "Determining current location…"
                    place == null -> "Choose GPS or tap the map to mark the hazard."
                    place.fromGps -> "Current GPS" +
                        (place.accuracyM?.let { " (~$it m accuracy)" } ?: "") + ": " +
                        String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude)
                    else -> "Map pin: " + String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (form.locating) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                OutlinedButton(
                    enabled = !form.locating && !form.submitting,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    onClick = {
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                            PackageManager.PERMISSION_GRANTED
                        if (fine) viewModel.useCurrentLocation() else askLocation = true
                    },
                ) {
                    Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("  Use GPS")
                }
                OutlinedButton(
                    enabled = !form.submitting,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    onClick = {
                        viewModel.startPin()
                        onPickOnMap()
                    },
                ) {
                    Icon(Icons.Rounded.Place, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("  Pick on map")
                }
            }
        }

        form.error?.let {
            StateBanner(tone = StatusTone.DANGER, title = "Cannot submit report", message = it)
        }

        Button(
            enabled = form.canSubmit,
            onClick = viewModel::submit,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(if (form.submitting) "  Submitting report…" else "  Submit hazard report")
        }
        if (form.submitting) LinearProgressIndicator(Modifier.fillMaxWidth())

        val unsent = queued.filter { it.delivery != Delivery.RECEIVED }
        if (unsent.isNotEmpty()) {
            SectionHeader("Waiting to Send (${unsent.size})")
            unsent.forEach { item ->
                val isFailed = item.delivery == Delivery.FAILED
                ResQSurfaceCard(tone = if (isFailed) StatusTone.DANGER else StatusTone.WARNING) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(categoryLabel(item.category), style = MaterialTheme.typography.titleSmall)
                        StatusBadge(
                            label = if (isFailed) "Unable to send" else "Saved offline",
                            tone = if (isFailed) StatusTone.DANGER else StatusTone.WARNING,
                        )
                    }
                    Text(item.description, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Observed ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.observedAtMs))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { viewModel.retry(item.id) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Retry now") }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Your Reports", style = MaterialTheme.typography.titleMedium)
            IconButton(
                onClick = viewModel::loadHistory,
                enabled = !history.loading,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh reports")
            }
        }
        if (history.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        history.error?.let {
            StateBanner(
                tone = StatusTone.WARNING,
                title = "Could not load past reports",
                message = "Try refreshing when connected.",
                actionLabel = "Retry",
                onAction = viewModel::loadHistory,
            )
        }
        if (history.loaded && history.items.isEmpty() && history.error == null) {
            EmptyStateCard(
                icon = Icons.Rounded.Info,
                title = "No reports yet",
                description = "Hazard reports you submit from this account appear here.",
            )
        }
        history.items.forEach { item ->
            ResQSurfaceCard(tone = hazardStatusTone(item.status)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(categoryLabel(item.category), style = MaterialTheme.typography.titleSmall)
                    StatusBadge(
                        label = statusLabel(item.status),
                        tone = hazardStatusTone(item.status),
                    )
                }
                Text(item.description, style = MaterialTheme.typography.bodyMedium)
                Text(
                    listOfNotNull(
                        "${severityLabel(item.severity)} severity",
                        "Reported ${utc(item.createdAt)}",
                        item.reviewReason?.let { "Note: $it" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (askLocation) AlertDialog(
        onDismissRequest = { askLocation = false },
        title = { Text("Use your location?") },
        text = { Text("Your precise location is used once to place this hazard report and sent only when you submit.") },
        confirmButton = { TextButton(onClick = { askLocation = false; permission.launch(LOCATION_PERMISSIONS) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { askLocation = false }) { Text("Not now") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(options: List<Pair<String, String>>, selected: String?, onSelect: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}
