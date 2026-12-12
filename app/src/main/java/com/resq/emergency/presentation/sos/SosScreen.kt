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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.config.EmergencyConfig
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.InfoCard
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.data.User
import com.resq.emergency.data.googleMapsUrl
import com.resq.emergency.data.sos.*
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

private fun time(ms: Long) = DateFormat.getDateTimeInstance().format(Date(ms))

fun transmissionStatusLabel(status: String): String = when (status) {
    TransmissionStatus.PENDING -> "Pending"
    TransmissionStatus.SENDING -> "Sending"
    TransmissionStatus.SMS_SENT -> "SMS sent"
    TransmissionStatus.SMS_DELIVERED -> "SMS delivered"
    TransmissionStatus.SERVER_RECEIVED -> "Server received"
    TransmissionStatus.RESPONDER_ACKNOWLEDGED -> "Responder acknowledged"
    TransmissionStatus.FAILED -> "Failed"
    else -> status
}

fun deliveryLabel(e: SosEntity) = when (e.delivery) {
    Delivery.RECEIVED -> "Server received"
    Delivery.FAILED -> "Failed"
    else -> "Pending"
}

fun rescueLabel(status: String?) = when (status) {
    "UNACKNOWLEDGED" -> "Not yet acknowledged by a responder"
    "ACKNOWLEDGED" -> "Responder acknowledged (help is not guaranteed)"
    "RESOLVED" -> "Marked resolved by a responder"
    "CANCELLED" -> "Cancelled"
    else -> "Not yet acknowledged by a responder"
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
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val nowGranted = context.granted(Manifest.permission.SEND_SMS)
        if (nowGranted && !smsGranted) viewModel.retryEligibleSms()
        smsGranted = nowGranted
    }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { ok -> ok }) {
            locationDenied = false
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
        SosDeliveryStatusScreen(
            sos = activeSos,
            transmissions = sosTransmissions,
            formattedSms = viewModel.smsMessage(activeSos),
            smsGranted = smsGranted,
            onRequestSmsPermission = { explainSms = true },
            onRetryTransmission = viewModel::retryTransmission,
            onRefresh = viewModel::refreshStatuses,
            onBack = { viewModel.openStatus(null) },
        )
    } else if (showConfirmation) {
        SosConfirmationScreen(
            form = form,
            notes = confirmNotes,
            onNotesChange = { confirmNotes = it.take(MAX_NOTES + 50) },
            confirmed = confirmGuard,
            onConfirmedChange = { confirmGuard = it },
            contactsCount = contacts.size,
            smsEnv = viewModel.smsEnvironment(),
            smsGranted = smsGranted,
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
        ScreenColumn("SOS") {
            Text(
                "Hybrid SOS sends your location and details via SMS to ${EmergencyConfig.HELPLINE_NUMBER} and your " +
                    "${contacts.size} connected contact(s), and syncs to the ResQ server when reachable.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = {
                    context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${EmergencyConfig.OFFICIAL_EMERGENCY_NUMBER}")))
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open dialer: call ${EmergencyConfig.OFFICIAL_EMERGENCY_NUMBER}") }
            Text("Official emergency number. Opening the dialer does not place the call automatically.", style = MaterialTheme.typography.bodySmall)

            Button(
                onClick = {
                    viewModel.preloadLastKnownIfPermitted()
                    confirmNotes = form.notes
                    confirmGuard = false
                    showConfirmation = true
                },
                enabled = form.valid && !form.sending,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828), contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
            ) { Text("SEND SOS", style = MaterialTheme.typography.headlineMedium) }
            if (form.sending) LinearProgressIndicator(Modifier.fillMaxWidth())
            form.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }

            InfoCard(
                "Emergency SMS Targets",
                "Helpline: ${EmergencyConfig.HELPLINE_NUMBER} (demo helpline)\n" +
                    "Connected personal contacts: ${contacts.size}\n" +
                    if (smsGranted) "Direct SMS permission: Granted" else "Direct SMS permission: Not granted (tap below to enable or use SMS app fallback)",
            ) {
                if (!smsGranted) {
                    OutlinedButton(onClick = { explainSms = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow automatic SMS permission")
                    }
                }
            }

            OutlinedTextField(
                value = form.headcount, onValueChange = viewModel::setHeadcount,
                label = { Text("People needing help") },
                isError = parseSosHeadcount(form.headcount) == null,
                supportingText = { if (parseSosHeadcount(form.headcount) == null) Text("Enter a whole number from 1 to 1000.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SOS_CATEGORIES.forEach { (value, label) ->
                    FilterChip(selected = form.category == value, onClick = { viewModel.setCategory(value) }, label = { Text(label) })
                }
            }
            OutlinedTextField(
                value = form.notes, onValueChange = viewModel::setNotes,
                label = { Text("Emergency description (optional)") },
                isError = form.notes.trim().length > MAX_NOTES,
                supportingText = { Text("${form.notes.trim().length}/$MAX_NOTES. Included in SMS and server alert if entered.") },
                minLines = 2, modifier = Modifier.fillMaxWidth(),
            )

            Text("Location", style = MaterialTheme.typography.titleMedium)
            val fix = form.fix
            if (fix != null) {
                val age = System.currentTimeMillis() - fix.capturedAtMs
                Text(
                    String.format(Locale.US, "%.6f, %.6f", fix.latitude, fix.longitude) +
                        (if (fix.isLastKnown) " (Last known)" else " (Current)") +
                        (fix.accuracyM?.let { "\nAccuracy: within about ${it.toInt()} m" } ?: "\nAccuracy unknown") +
                        "\nCaptured: ${time(fix.capturedAtMs)}" +
                        "\nMap: ${googleMapsUrl(fix.latitude, fix.longitude)}" +
                        if (age > STALE_LOCATION_MS) "\nThis position is old and may not match where you are now." else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Text(form.locationMessage ?: "No location attached yet. ResQ will attempt a quick GPS fix when sending, or send without coordinates.")
            }
            if (form.locating) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedButton(enabled = !form.locating, onClick = {
                    if (LOCATION_PERMISSIONS.any { context.granted(it) }) {
                        viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
                    } else explainLocation = true
                }) { Text(if (fix == null) "Get GPS location" else "Update GPS") }
                if (fix != null) TextButton(onClick = viewModel::clearLocation) { Text("Remove") }
            }
            if (locationDenied) TextButton(onClick = {
                context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }) { Text("Open app settings") }
            if (fix == null && form.locationMessage?.startsWith("No location") == true) TextButton(onClick = {
                context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }) { Text("Open location settings") }

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SOS history", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = viewModel::refreshStatuses) { Text("Refresh") }
            }
            if (alerts.isEmpty()) Text("No SOS alerts sent from this phone.")
            alerts.forEach { e ->
                val txList = transmissions.filter { it.sosId == e.id }
                val smsSummary = if (txList.isEmpty()) "" else {
                    val smsRows = txList.filter { it.channel != TransmissionChannel.SERVER }
                    val sentCount = smsRows.count {
                        it.status == TransmissionStatus.SMS_SENT || it.status == TransmissionStatus.SMS_DELIVERED
                    }
                    "\nSMS: $sentCount/${smsRows.size} sent"
                }
                InfoCard(
                    "${deliveryLabel(e)} · ${time(e.createdAtMs)}",
                    listOfNotNull(
                        "ID: ${e.id}",
                        "${e.category.lowercase().replaceFirstChar { it.titlecase() }}, ${e.headcount} people",
                        e.notes?.let { "Situation: $it" },
                        if (e.latitude != null) {
                            (if (e.locationIsLastKnown) "Last known location attached" else "Location attached")
                        } else "Location unavailable",
                        rescueLabel(e.rescueStatus) + smsSummary,
                    ).joinToString("\n"),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        Button(onClick = { viewModel.openStatus(e.id) }) { Text("Delivery status") }
                        if (e.delivery != Delivery.RECEIVED) {
                            OutlinedButton(onClick = { viewModel.retry(e.id) }) { Text("Retry server") }
                        }
                    }
                }
            }
        }
    }

    if (explainLocation) AlertDialog(
        onDismissRequest = { explainLocation = false },
        title = { Text("Attach your location?") },
        text = { Text("ResQ reads your GPS/network location once for this SOS and includes it in SMS alerts and server requests.") },
        confirmButton = {
            TextButton(onClick = { explainLocation = false; locationPermission.launch(LOCATION_PERMISSIONS) }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = { explainLocation = false }) { Text("Not now") } },
    )

    if (explainSms) AlertDialog(
        onDismissRequest = { explainSms = false },
        title = { Text("Allow SMS sending?") },
        text = {
            Text(
                "ResQ uses SMS permission only when you activate SOS, to automatically send your location and details to " +
                    "${EmergencyConfig.HELPLINE_NUMBER} and your connected emergency contacts even when internet is unavailable.",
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
    onRequestSmsPermission: () -> Unit,
    onSendNow: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Text("Confirm Emergency SOS", style = MaterialTheme.typography.headlineMedium, color = Color(0xFFC62828))
        Text(
            "Review your details and confirm below to trigger emergency SMS alerts and server notification immediately.",
            style = MaterialTheme.typography.bodyMedium,
        )

        val locSummary = form.fix?.let {
            val kind = if (it.isLastKnown) "Last known location" else "Current location"
            String.format(Locale.US, "%s: %.6f, %.6f\nCaptured: %s", kind, it.latitude, it.longitude, time(it.capturedAtMs))
        } ?: "No GPS fix cached yet — ResQ will check briefly for GPS/last known location on send, or send without coordinates."
        InfoCard("Location", locSummary)

        InfoCard(
            "Recipients",
            "Helpline (SMS): ${EmergencyConfig.HELPLINE_NUMBER}\n" +
                "Connected emergency contacts (SMS): $contactsCount\n" +
                "ResQ Backend Server: Synced if reachable\n" +
                if (!smsEnv.canSendDirectly) "Direct SMS notice: ${smsEnv.reason} (you can still send to server and use SMS composer fallback)" else "Direct SMS ready",
        ) {
            if (!smsGranted) {
                OutlinedButton(onClick = onRequestSmsPermission, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant SMS permission first")
                }
            }
        }

        OutlinedTextField(
            value = notes,
            onValueChange = onNotesChange,
            label = { Text("Emergency description (optional)") },
            supportingText = { Text("Optional — leave empty to send SOS immediately.") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                Checkbox(checked = confirmed, onCheckedChange = onConfirmedChange)
                Text(
                    "I confirm I need emergency assistance and want to send SOS alerts now.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Button(
            onClick = onSendNow,
            enabled = confirmed && notes.trim().length <= MAX_NOTES && !form.sending,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828), contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) {
            Text("Send SOS Now", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
            Text("Cancel")
        }
    }
}

@Composable
private fun SosDeliveryStatusScreen(
    sos: SosEntity,
    transmissions: List<SosTransmissionEntity>,
    formattedSms: String,
    smsGranted: Boolean,
    onRequestSmsPermission: () -> Unit,
    onRetryTransmission: (String) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val helplineTx = transmissions.firstOrNull { it.channel == TransmissionChannel.SMS_HELPLINE }
    val contactTxs = transmissions.filter { it.channel == TransmissionChannel.SMS_CONTACT }
    val serverTx = transmissions.firstOrNull { it.channel == TransmissionChannel.SERVER }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("SOS Delivery Status", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = onRefresh) { Text("Refresh") }
        }

        InfoCard(
            "SOS Request",
            listOfNotNull(
                "SOS ID: ${sos.id}",
                "Description: ${sos.notes ?: "None provided"}",
                if (sos.latitude != null && sos.longitude != null) {
                    val kind = if (sos.locationIsLastKnown) "Last known location" else "Location"
                    String.format(Locale.US, "%s: %.6f, %.6f", kind, sos.latitude, sos.longitude) +
                        (sos.capturedAtMs?.let { "\nCaptured: ${time(it)}" } ?: "") +
                        "\nMap: ${googleMapsUrl(sos.latitude, sos.longitude)}"
                } else "Location: Unavailable",
                "Created: ${time(sos.createdAtMs)}",
            ).joinToString("\n"),
        )

        if (!smsGranted) {
            InfoCard(
                "SMS Permission Required for Automatic Sending",
                "Direct SMS sending is blocked until SMS permission is allowed. You can grant permission or use \"Send via SMS app\" below.",
            ) {
                Button(onClick = onRequestSmsPermission, modifier = Modifier.fillMaxWidth()) {
                    Text("Allow SMS permission")
                }
            }
        }

        Text("Helpline SMS", style = MaterialTheme.typography.titleMedium)
        if (helplineTx != null) {
            TransmissionCard(
                tx = helplineTx,
                fallbackMessage = formattedSms,
                onRetry = { onRetryTransmission(helplineTx.id) },
                onOpenComposer = { phone ->
                    context.open(
                        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))
                            .putExtra("sms_body", formattedSms),
                    )
                },
            )
        } else {
            Text("No helpline SMS record.")
        }

        Text("Connected Contacts SMS (${contactTxs.size})", style = MaterialTheme.typography.titleMedium)
        if (contactTxs.isEmpty()) {
            InfoCard(
                "No personal contacts connected",
                "Add emergency contacts under Profile -> Connected Contacts to notify them automatically.",
            )
        } else {
            contactTxs.forEach { tx ->
                TransmissionCard(
                    tx = tx,
                    fallbackMessage = formattedSms,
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

        Text("Backend Server & Responder Status", style = MaterialTheme.typography.titleMedium)
        val serverStatusText = serverTx?.let { transmissionStatusLabel(it.status) } ?: deliveryLabel(sos)
        InfoCard(
            "Server synchronization: $serverStatusText",
            listOfNotNull(
                "Responder status: ${rescueLabel(sos.rescueStatus)}",
                if (serverTx?.status == TransmissionStatus.SERVER_RECEIVED) {
                    "Note: Server receipt means the alert is stored; it is NOT acknowledged until a responder accepts it."
                } else null,
                serverTx?.lastError?.let { "Detail: $it" } ?: sos.lastError?.let { "Detail: $it" },
            ).joinToString("\n"),
        ) {
            if (serverTx != null &&
                serverTx.status != TransmissionStatus.SERVER_RECEIVED &&
                serverTx.status != TransmissionStatus.RESPONDER_ACKNOWLEDGED
            ) {
                OutlinedButton(onClick = { onRetryTransmission(serverTx.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Retry server sync")
                }
            }
        }

        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("Back to SOS")
        }
    }
}

@Composable
private fun TransmissionCard(
    tx: SosTransmissionEntity,
    fallbackMessage: String,
    onRetry: () -> Unit,
    onOpenComposer: (String) -> Unit,
) {
    val label = transmissionStatusLabel(tx.status)
    val isTerminal = SosRetryPolicy.isTerminalSms(tx.status)
    val details = listOfNotNull(
        tx.recipientPhone?.let { "Number: $it" },
        "Status: $label",
        if (tx.status == TransmissionStatus.SMS_SENT) "Handed to carrier; delivery receipt not yet confirmed." else null,
        if (tx.status == TransmissionStatus.SENDING) "Sending via carrier; awaiting confirmation." else null,
        tx.lastError?.let { "Info: $it" },
        "Updated: ${time(tx.updatedAtMs)}",
    ).joinToString("\n")
    InfoCard(tx.recipientName, details) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (!isTerminal) {
                OutlinedButton(onClick = onRetry) { Text("Retry SMS") }
            }
            tx.recipientPhone?.let { phone ->
                OutlinedButton(onClick = { onOpenComposer(phone) }) {
                    Text("Send via SMS app")
                }
            }
        }
    }
}
