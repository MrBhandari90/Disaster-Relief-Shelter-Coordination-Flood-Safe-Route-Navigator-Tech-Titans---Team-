package com.resq.emergency.presentation.sos

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.config.EmergencyConfig
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.EmptyStateCard
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.core.ui.SectionHeader
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.data.SosCreatorProgressOut
import com.resq.emergency.data.User
import com.resq.emergency.data.googleMapsUrl
import com.resq.emergency.data.sos.Delivery
import com.resq.emergency.data.sos.SmsEnvironmentStatus
import com.resq.emergency.data.sos.SosEntity
import com.resq.emergency.data.sos.SosMessageFormatter
import com.resq.emergency.data.sos.SosRetryPolicy
import com.resq.emergency.data.sos.SosTransmissionEntity
import com.resq.emergency.data.sos.TransmissionChannel
import com.resq.emergency.data.sos.TransmissionStatus
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_COARSE_LOCATION,
    Manifest.permission.ACCESS_FINE_LOCATION,
)

private fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
private fun Context.open(intent: Intent) {
    try { startActivity(intent) } catch (_: ActivityNotFoundException) { }
}

private fun time(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

fun transmissionStatusLabel(status: String): String = when (status) {
    TransmissionStatus.PENDING -> "Waiting for connection"
    TransmissionStatus.SENDING -> "Sending emergency message"
    TransmissionStatus.SMS_SENT -> "SMS sent"
    TransmissionStatus.SMS_DELIVERED -> "SMS delivered"
    TransmissionStatus.SERVER_RECEIVED -> "Request received by server"
    TransmissionStatus.RESPONDER_ACKNOWLEDGED -> "Responder acknowledged"
    TransmissionStatus.FAILED -> "Unable to send"
    else -> status
}

private fun transmissionTone(status: String): StatusTone = when (status) {
    TransmissionStatus.SMS_DELIVERED,
    TransmissionStatus.SERVER_RECEIVED,
    TransmissionStatus.RESPONDER_ACKNOWLEDGED -> StatusTone.SAFE
    TransmissionStatus.SMS_SENT,
    TransmissionStatus.SENDING -> StatusTone.INFO
    TransmissionStatus.PENDING -> StatusTone.WARNING
    TransmissionStatus.FAILED -> StatusTone.DANGER
    else -> StatusTone.NEUTRAL
}

fun deliveryLabel(e: SosEntity) = when (e.delivery) {
    Delivery.RECEIVED -> "Request received by server"
    Delivery.FAILED -> "Unable to send"
    else -> "Waiting for connection"
}

private fun deliveryTone(e: SosEntity): StatusTone = when (e.delivery) {
    Delivery.RECEIVED -> StatusTone.SAFE
    Delivery.FAILED -> StatusTone.DANGER
    else -> StatusTone.WARNING
}

fun rescueLabel(status: String?) = when (status) {
    "UNACKNOWLEDGED" -> "Awaiting responder review"
    "ACKNOWLEDGED" -> "Responder acknowledged (help dispatch not confirmed)"
    "RESOLVED" -> "Marked resolved by responder"
    "CANCELLED" -> "Cancelled"
    else -> "Awaiting responder review"
}

fun smsText(e: SosEntity): String = SosMessageFormatter.format(
    userName = e.userName,
    description = e.notes,
    latitude = e.latitude,
    longitude = e.longitude,
    capturedAtMs = e.capturedAtMs,
    isLastKnown = e.locationIsLastKnown,
    sosId = e.id,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SosScreen(user: User, viewModel: SosViewModel = viewModel()) {
    val context = LocalContext.current
    val form by viewModel.form.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val transmissions by viewModel.transmissions.collectAsStateWithLifecycle()
    val contacts by viewModel.connectedContacts.collectAsStateWithLifecycle()
    val activeStatusId by viewModel.activeStatusSosId.collectAsStateWithLifecycle()
    val communityProgress by viewModel.communityProgress.collectAsStateWithLifecycle()

    var showConfirmation by remember { mutableStateOf(false) }
    var confirmNotes by remember { mutableStateOf("") }
    var confirmGuard by remember { mutableStateOf(false) }
    var explainLocation by remember { mutableStateOf(false) }
    var explainSms by remember { mutableStateOf(false) }
    var locationDenied by remember { mutableStateOf(false) }
    var smsGranted by remember { mutableStateOf(context.granted(Manifest.permission.SEND_SMS)) }

    LaunchedEffect(user.id) {
        viewModel.bind(user.id)
        viewModel.preloadLastKnownIfPermitted()
        if (LOCATION_PERMISSIONS.any { context.granted(it) } && form.fix == null) {
            viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val nowGranted = context.granted(Manifest.permission.SEND_SMS)
        if (nowGranted && !smsGranted) viewModel.retryEligibleSms()
        smsGranted = nowGranted
    }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { ok -> ok }) {
            locationDenied = false
            viewModel.preloadLastKnownIfPermitted()
            viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
        } else {
            locationDenied = true
            viewModel.locationDenied()
        }
    }

    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        smsGranted = granted
        if (granted) viewModel.retryEligibleSms()
    }

    val activeSos = activeStatusId?.let { id -> alerts.firstOrNull { it.id == id } }
    if (activeSos != null) {
        val sosTransmissions = transmissions.filter { it.sosId == activeSos.id }
        val serverId = activeSos.serverId
        LaunchedEffect(serverId, activeSos.delivery) {
            if (serverId != null && activeSos.delivery == Delivery.RECEIVED) {
                viewModel.refreshCommunityProgress(serverId)
            }
        }
        SosDeliveryStatusScreen(
            sos = activeSos,
            transmissions = sosTransmissions,
            smsGranted = smsGranted,
            communityProgress = serverId?.let { communityProgress[it] },
            onRequestSmsPermission = { explainSms = true },
            onRetryTransmission = viewModel::retryTransmission,
            onResolveEmergency = { serverId?.let(viewModel::resolveCommunitySos) },
            onRefresh = viewModel::refreshStatuses,
            onBack = { viewModel.openStatus(null) },
        )
    } else if (showConfirmation) {
        val locGranted = LOCATION_PERMISSIONS.any { context.granted(it) }
        SosConfirmationScreen(
            form = form,
            notes = confirmNotes,
            onNotesChange = { confirmNotes = it.take(MAX_NOTES + 50) },
            confirmed = confirmGuard,
            onConfirmedChange = { confirmGuard = it },
            contactsCount = contacts.size,
            smsEnv = viewModel.smsEnvironment(),
            smsGranted = smsGranted,
            locationGranted = locGranted,
            onRequestLocationPermission = { explainLocation = true },
            onRefreshLocation = {
                if (locGranted) {
                    viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
                } else {
                    explainLocation = true
                }
            },
            onRequestSmsPermission = { explainSms = true },
            onSendNow = {
                showConfirmation = false
                confirmGuard = false
                viewModel.confirmSend(user, confirmNotes)
            },
            onCancel = {
                showConfirmation = false
                confirmGuard = false
            },
        )
    } else {
        ScreenColumn("Emergency SOS") {
            Call112Button()

            // Prominent Zero-Delay Emergency Trigger
            Button(
                onClick = {
                    viewModel.preloadLastKnownIfPermitted()
                    if (LOCATION_PERMISSIONS.any { context.granted(it) } && (form.fix == null || form.fix?.isLastKnown == true)) {
                        viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
                    }
                    confirmNotes = form.notes
                    confirmGuard = false
                    showConfirmation = true
                },
                enabled = form.valid && !form.sending,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ResQTheme.semantic.danger,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 104.dp)
                    .semantics { contentDescription = "Send SOS emergency alert" },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = Spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f),
                        modifier = Modifier.size(52.dp),
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.padding(12.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("SEND SOS", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "SMS to helpline & ${contacts.size} contact(s) + server sync",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                        )
                    }
                }
            }

            if (form.sending) {
                StateBanner(tone = StatusTone.INFO, title = "Preparing SOS", message = "Sending emergency messages and alert…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            form.message?.let {
                StateBanner(tone = StatusTone.DANGER, title = "SOS Notice", message = it)
            }

            // SMS & Recipients Card
            ResQSurfaceCard(tone = if (smsGranted) StatusTone.SAFE else StatusTone.WARNING) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Alert Channels", style = MaterialTheme.typography.titleMedium)
                    StatusBadge(
                        label = if (smsGranted) "SMS Ready" else "Permission needed",
                        tone = if (smsGranted) StatusTone.SAFE else StatusTone.WARNING,
                    )
                }
                Text(
                    "Helpline: ${EmergencyConfig.HELPLINE_NUMBER}\nConnected personal contacts: ${contacts.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!smsGranted) {
                    OutlinedButton(
                        onClick = { explainSms = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Phone, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("  Enable direct emergency SMS")
                    }
                }
            }

            // Current / Last Known Location Card
            val fix = form.fix
            ResQSurfaceCard(tone = if (fix != null) StatusTone.SAFE else StatusTone.NEUTRAL) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("GPS Coordinates", style = MaterialTheme.typography.titleMedium)
                    StatusBadge(
                        label = when {
                            fix == null -> "Not attached"
                            fix.isLastKnown -> "Last known"
                            else -> "GPS fixed"
                        },
                        tone = when {
                            fix == null -> StatusTone.NEUTRAL
                            fix.isLastKnown -> StatusTone.WARNING
                            else -> StatusTone.SAFE
                        },
                    )
                }
                if (fix != null) {
                    val age = System.currentTimeMillis() - fix.capturedAtMs
                    Text(
                        String.format(Locale.US, "%.6f, %.6f", fix.latitude, fix.longitude) +
                            (fix.accuracyM?.let { " (±${it.toInt()} m)" } ?: "") +
                            "\nCaptured: ${time(fix.capturedAtMs)}" +
                            if (age > STALE_LOCATION_MS) "\nWarning: older position; tap Update GPS if moving." else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        form.locationMessage
                            ?: "No location attached yet. ResQ checks briefly for GPS when you send SOS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (form.locating) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    OutlinedButton(
                        enabled = !form.locating,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = {
                            if (LOCATION_PERMISSIONS.any { context.granted(it) }) {
                                viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
                            } else explainLocation = true
                        },
                    ) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(if (fix == null) "  Get GPS" else "  Update GPS")
                    }
                    if (fix != null) {
                        TextButton(
                            onClick = viewModel::clearLocation,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Remove") }
                    }
                }
                if (locationDenied) {
                    TextButton(
                        onClick = {
                            context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Open app settings") }
                }
                if (fix == null && form.locationMessage?.startsWith("No location") == true) {
                    TextButton(
                        onClick = { context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Open device location settings") }
                }
            }

            // Incident Details
            ResQSurfaceCard {
                Text("Situation Details (Optional)", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    SOS_CATEGORIES.forEach { (value, label) ->
                        FilterChip(
                            selected = form.category == value,
                            onClick = { viewModel.setCategory(value) },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = form.headcount,
                    onValueChange = viewModel::setHeadcount,
                    label = { Text("People needing help") },
                    isError = parseSosHeadcount(form.headcount) == null,
                    supportingText = {
                        if (parseSosHeadcount(form.headcount) == null) Text("Enter a whole number from 1 to 1000.")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.notes,
                    onValueChange = viewModel::setNotes,
                    label = { Text("Emergency description (optional)") },
                    isError = form.notes.trim().length > MAX_NOTES,
                    supportingText = {
                        Text("${form.notes.trim().length}/$MAX_NOTES. Included in SMS and alert if filled.")
                    },
                    minLines = 2,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Recent SOS History
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Recent SOS Alerts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                IconButton(onClick = viewModel::refreshStatuses, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh SOS status")
                }
            }
            if (alerts.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Rounded.CheckCircle,
                    title = "No SOS alerts sent",
                    description = "Sent and queued emergency requests from this device will appear here.",
                )
            }
            alerts.forEach { e ->
                val txList = transmissions.filter { it.sosId == e.id }
                val smsRows = txList.filter { it.channel != TransmissionChannel.SERVER }
                val sentCount = smsRows.count {
                    it.status == TransmissionStatus.SMS_SENT || it.status == TransmissionStatus.SMS_DELIVERED
                }
                val tone = deliveryTone(e)
                ResQSurfaceCard(tone = tone) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${e.category.lowercase().replaceFirstChar { it.titlecase() }} · ${e.headcount} person(s)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(time(e.createdAtMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusBadge(label = deliveryLabel(e), tone = tone)
                    }
                    e.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text(
                        listOfNotNull(
                            if (e.latitude != null) {
                                if (e.locationIsLastKnown) "Last known coordinates attached" else "GPS coordinates attached"
                            } else "Coordinates unavailable",
                            if (smsRows.isNotEmpty()) "SMS: $sentCount/${smsRows.size} sent" else null,
                            rescueLabel(e.rescueStatus),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    ) {
                        Button(
                            onClick = { viewModel.openStatus(e.id) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Delivery status") }
                        if (e.delivery != Delivery.RECEIVED) {
                            OutlinedButton(
                                onClick = { viewModel.retry(e.id) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Retry") }
                        }
                    }
                }
            }
        }
    }

    if (explainLocation) AlertDialog(
        onDismissRequest = { explainLocation = false },
        title = { Text("Attach your location?") },
        text = { Text("ResQ reads your location once for this SOS alert and includes it in emergency SMS and alert requests.") },
        confirmButton = {
            TextButton(onClick = { explainLocation = false; locationPermission.launch(LOCATION_PERMISSIONS) }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = { explainLocation = false }) { Text("Not now") } },
    )

    if (explainSms) AlertDialog(
        onDismissRequest = { explainSms = false },
        title = { Text("Allow emergency SMS?") },
        text = {
            Text(
                "Used only when you send SOS, to text your location directly to ${EmergencyConfig.HELPLINE_NUMBER} " +
                    "and your connected contacts even without internet.",
            )
        },
        confirmButton = {
            TextButton(onClick = { explainSms = false; smsPermission.launch(Manifest.permission.SEND_SMS) }) {
                Text("Allow SMS")
            }
        },
        dismissButton = { TextButton(onClick = { explainSms = false }) { Text("Not now") } },
    )
}

@Composable
private fun SosConfirmationScreen(
    form: SosFormState,
    notes: String,
    onNotesChange: (String) -> Unit,
    confirmed: Boolean,
    onConfirmedChange: (Boolean) -> Unit,
    contactsCount: Int,
    smsEnv: SmsEnvironmentStatus,
    smsGranted: Boolean,
    locationGranted: Boolean,
    onRequestLocationPermission: () -> Unit,
    onRefreshLocation: () -> Unit,
    onRequestSmsPermission: () -> Unit,
    onSendNow: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = ResQTheme.semantic.danger, modifier = Modifier.size(28.dp))
            Text(
                "Confirm Emergency SOS",
                style = MaterialTheme.typography.headlineMedium,
                color = ResQTheme.semantic.danger,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            "Verify your recipients and location below, check confirmation, and tap Send SOS Now.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val locSummary = form.fix?.let {
            val kind = if (it.isLastKnown) "Last known coordinates" else "Current GPS coordinates"
            String.format(Locale.US, "%s: %.6f, %.6f\nCaptured: %s", kind, it.latitude, it.longitude, time(it.capturedAtMs))
        } ?: when {
            !locationGranted -> "Location permission is not enabled. Grant permission below so your SMS includes coordinates."
            form.locating -> "Searching for GPS/network coordinates…"
            else -> form.locationMessage ?: "No location fix attached yet. Tap Get GPS below or make sure device Location is turned ON."
        }

        ResQSurfaceCard(tone = if (form.fix != null) StatusTone.SAFE else StatusTone.WARNING) {
            Text("Location to Share", style = MaterialTheme.typography.titleSmall)
            Text(locSummary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (form.locating) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!locationGranted) {
                OutlinedButton(
                    onClick = onRequestLocationPermission,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Allow location permission") }
            } else {
                OutlinedButton(
                    onClick = onRefreshLocation,
                    enabled = !form.locating,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(if (form.fix == null) "Get GPS location" else "Refresh GPS location") }
            }
        }

        ResQSurfaceCard {
            Text("Emergency Recipients", style = MaterialTheme.typography.titleSmall)
            Text(
                "• Rescue Helpline SMS: ${EmergencyConfig.HELPLINE_NUMBER}\n" +
                    "• Connected personal contacts: $contactsCount\n" +
                    "• Response team server: Synced when online\n" +
                    if (!smsEnv.canSendDirectly) "Notice: ${smsEnv.reason}. SMS app fallback remains available." else "Direct SMS sending ready",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!smsGranted) {
                OutlinedButton(
                    onClick = onRequestSmsPermission,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Allow direct SMS first") }
            }
        }

        OutlinedTextField(
            value = notes,
            onValueChange = onNotesChange,
            label = { Text("Emergency description (optional)") },
            supportingText = { Text("Leave blank to send immediately.") },
            minLines = 2,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        )

        Surface(
            onClick = { onConfirmedChange(!confirmed) },
            shape = MaterialTheme.shapes.medium,
            color = if (confirmed) ResQTheme.semantic.dangerContainer else MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (confirmed) ResQTheme.semantic.danger else MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                Checkbox(checked = confirmed, onCheckedChange = onConfirmedChange)
                Text(
                    "I confirm I need emergency help and want to transmit this SOS alert now.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Button(
            onClick = onSendNow,
            enabled = confirmed && notes.trim().length <= MAX_NOTES && !form.sending,
            colors = ButtonDefaults.buttonColors(
                containerColor = ResQTheme.semantic.danger,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(20.dp))
            Text("  SEND SOS NOW", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Cancel") }
    }
}

@Composable
private fun SosDeliveryStatusScreen(
    sos: SosEntity,
    transmissions: List<SosTransmissionEntity>,
    smsGranted: Boolean,
    communityProgress: SosCreatorProgressOut?,
    onRequestSmsPermission: () -> Unit,
    onRetryTransmission: (String) -> Unit,
    onResolveEmergency: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val helplineTx = transmissions.firstOrNull { it.channel == TransmissionChannel.SMS_HELPLINE }
    val contactTxs = transmissions.filter { it.channel == TransmissionChannel.SMS_CONTACT }
    val serverTx = transmissions.firstOrNull { it.channel == TransmissionChannel.SERVER }
    val formattedSms = remember(sos) { smsText(sos) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to SOS")
                }
                Text("SOS Delivery Status", style = MaterialTheme.typography.titleLarge)
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status")
            }
        }

        ResQSurfaceCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Emergency Alert Summary", style = MaterialTheme.typography.titleMedium)
                StatusBadge(label = deliveryLabel(sos), tone = deliveryTone(sos))
            }
            Text(
                listOfNotNull(
                    "Created: ${time(sos.createdAtMs)}",
                    sos.notes?.let { "Situation: $it" } ?: "Situation: Not specified",
                    if (sos.latitude != null && sos.longitude != null) {
                        val kind = if (sos.locationIsLastKnown) "Last known position" else "GPS position"
                        String.format(Locale.US, "%s: %.5f, %.5f", kind, sos.latitude, sos.longitude) +
                            (sos.capturedAtMs?.let { " (${time(it)})" } ?: "") +
                            "\nMap link: ${googleMapsUrl(sos.latitude, sos.longitude)}"
                    } else "Location: Unavailable",
                    "Ref: ${sos.id.take(8)}",
                ).joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!smsGranted) {
            StateBanner(
                tone = StatusTone.WARNING,
                title = "Direct SMS permission blocked",
                message = "Allow SMS permission for automatic sending, or send manually using your SMS app below.",
                actionLabel = "Allow SMS",
                onAction = onRequestSmsPermission,
            )
        }

        SectionHeader("Helpline SMS")
        if (helplineTx != null) {
            TransmissionCard(
                tx = helplineTx,
                onRetry = { onRetryTransmission(helplineTx.id) },
                onOpenComposer = { phone ->
                    context.open(
                        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))
                            .putExtra("sms_body", formattedSms),
                    )
                },
            )
        } else {
            EmptyStateCard(
                icon = Icons.Rounded.Phone,
                title = "No helpline record",
                description = "No SMS transmission was scheduled for the helpline.",
            )
        }

        SectionHeader("Connected Contacts (${contactTxs.size})")
        if (contactTxs.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Rounded.Phone,
                title = "No connected contacts",
                description = "Add trusted people under Profile -> Connected Contacts so future SOS alerts text them automatically.",
            )
        } else {
            contactTxs.forEach { tx ->
                TransmissionCard(
                    tx = tx,
                    onRetry = { onRetryTransmission(tx.id) },
                    onOpenComposer = { phone ->
                        context.open(
                            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))
                                .putExtra("sms_body", formattedSms),
                        )
                    },
                )
            }
        }

        SectionHeader("Server & Responder Status")
        val serverStatusCode = serverTx?.status ?: if (sos.delivery == Delivery.RECEIVED) TransmissionStatus.SERVER_RECEIVED else Delivery.PENDING
        val serverLabel = serverTx?.let { transmissionStatusLabel(it.status) } ?: deliveryLabel(sos)
        ResQSurfaceCard(tone = transmissionTone(serverStatusCode)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Server Sync", style = MaterialTheme.typography.titleSmall)
                StatusBadge(label = serverLabel, tone = transmissionTone(serverStatusCode))
            }
            Text(
                listOfNotNull(
                    "Responder: ${rescueLabel(sos.rescueStatus)}",
                    if (serverTx?.status == TransmissionStatus.SERVER_RECEIVED) {
                        "Alert stored on server. Acknowledgement updates once a responder accepts your request."
                    } else null,
                    if (serverTx?.lastError != null || sos.lastError != null) {
                        "Sync pending retry when connection stabilizes."
                    } else null,
                ).joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (serverTx != null &&
                serverTx.status != TransmissionStatus.SERVER_RECEIVED &&
                serverTx.status != TransmissionStatus.RESPONDER_ACKNOWLEDGED
            ) {
                OutlinedButton(
                    onClick = { onRetryTransmission(serverTx.id) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Retry sync now") }
            }
        }

        if (sos.delivery == Delivery.RECEIVED && communityProgress != null) {
            SectionHeader("Nearby Community Response")
            val msg = when (communityProgress.lifecycleStatus) {
                "SOS_RECEIVED" ->
                    if (communityProgress.eligibleCount == 0) "Your SOS request has been received. No nearby responders have been identified yet."
                    else "Your SOS request has been received. Preparing nearby alerts."
                "NEARBY_USERS_NOTIFIED" ->
                    if (communityProgress.acceptedRespondersCount == 0) "Nearby users are being notified. Waiting for a responder."
                    else "Nearby users have been notified."
                "ASSISTANCE_OFFERED" ->
                    if (communityProgress.acceptedRespondersCount > 1) "${communityProgress.acceptedRespondersCount} nearby users have offered assistance."
                    else "A nearby user has offered assistance."
                "RESPONDER_EN_ROUTE" -> "Your responder is on the way."
                "RESPONDER_ARRIVED" -> "A volunteer responder has arrived near your location."
                "ASSISTANCE_CANCELLED" -> "Community assistance was cancelled."
                "EMERGENCY_RESOLVED" -> "Emergency marked resolved."
                else -> "Community response active."
            }
            val tone = when (communityProgress.lifecycleStatus) {
                "ASSISTANCE_OFFERED", "RESPONDER_EN_ROUTE", "RESPONDER_ARRIVED" -> StatusTone.SAFE
                "EMERGENCY_RESOLVED" -> StatusTone.NEUTRAL
                else -> StatusTone.INFO
            }
            ResQSurfaceCard(tone = tone) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Community Rescue Status", style = MaterialTheme.typography.titleSmall)
                    StatusBadge(
                        communityProgress.lifecycleStatus.replace('_', ' '),
                        tone,
                    )
                }
                Text(msg, style = MaterialTheme.typography.bodyMedium)
                Text(
                    listOfNotNull(
                        "Eligible nearby users: ${communityProgress.eligibleCount}",
                        "Notification attempts: ${communityProgress.notificationAttempts} · Sent: ${communityProgress.sentCount} · Confirmed: ${communityProgress.confirmedDeliveryCount}",
                        "Volunteer responders offering help: ${communityProgress.acceptedRespondersCount}",
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                communityProgress.responders.forEach { r ->
                    Text(
                        "• ${r.responderName} (${r.status.lowercase().replace('_', ' ')}) — ${r.verificationNote}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (communityProgress.lifecycleStatus != "EMERGENCY_RESOLVED") {
                    OutlinedButton(
                        onClick = onResolveEmergency,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Confirm emergency resolved") }
                }
            }
        }

        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Back to SOS") }
    }
}

@Composable
private fun TransmissionCard(
    tx: SosTransmissionEntity,
    onRetry: () -> Unit,
    onOpenComposer: (String) -> Unit,
) {
    val label = transmissionStatusLabel(tx.status)
    val tone = transmissionTone(tx.status)
    val isTerminal = SosRetryPolicy.isTerminalSms(tx.status)
    ResQSurfaceCard(tone = tone) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tx.recipientName, style = MaterialTheme.typography.titleSmall)
                tx.recipientPhone?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            StatusBadge(label = label, tone = tone)
        }
        val subDetail = listOfNotNull(
            if (tx.status == TransmissionStatus.SMS_SENT) "Sent to carrier; awaiting delivery confirmation." else null,
            if (tx.status == TransmissionStatus.SENDING) "Sending emergency SMS…" else null,
            if (tx.status == TransmissionStatus.FAILED) "Automatic SMS could not complete. Try again or send via SMS app." else null,
            "Updated ${time(tx.updatedAtMs)}",
        ).joinToString(" · ")
        Text(subDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (!isTerminal) {
                OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Retry SMS") }
            }
            tx.recipientPhone?.let { phone ->
                OutlinedButton(
                    onClick = { onOpenComposer(phone) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Send via SMS app") }
            }
        }
    }
}
