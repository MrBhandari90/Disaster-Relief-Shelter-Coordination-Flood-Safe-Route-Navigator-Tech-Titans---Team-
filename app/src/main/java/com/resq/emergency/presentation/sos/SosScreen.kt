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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.InfoCard
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.data.User
import com.resq.emergency.data.sos.Delivery
import com.resq.emergency.data.sos.SosEntity
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
private const val EMERGENCY_NUMBER = "112" // India

private fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
private fun Context.open(intent: Intent) {
    try { startActivity(intent) } catch (_: ActivityNotFoundException) { }
}

private fun time(ms: Long) = DateFormat.getDateTimeInstance().format(Date(ms))

fun deliveryLabel(e: SosEntity) = when (e.delivery) {
    Delivery.RECEIVED -> "Received by ResQ server"
    Delivery.FAILED -> "Not accepted by the server"
    else -> "Saved locally — not sent"
}

fun rescueLabel(status: String?) = when (status) {
    "UNACKNOWLEDGED" -> "Not yet acknowledged by a responder"
    "ACKNOWLEDGED" -> "Acknowledged by a responder. Help is not guaranteed."
    "RESOLVED" -> "Marked resolved by a responder"
    "CANCELLED" -> "Cancelled"
    else -> null
}

/** Text for a trusted contact. Opening the composer proves nothing about delivery. */
fun smsText(e: SosEntity): String = buildString {
    append("SOS from ResQ (${e.category.lowercase().replaceFirstChar { it.titlecase() }}, ${e.headcount} people). ")
    if (e.latitude != null && e.longitude != null) {
        append(String.format(Locale.US, "Location %.5f, %.5f", e.latitude, e.longitude))
        e.accuracyM?.let { append(" (within about ${it.toInt()} m)") }
        e.capturedAtMs?.let { append(", captured ${time(it)}") }
        append(String.format(Locale.US, ". https://www.openstreetmap.org/?mlat=%.5f&mlon=%.5f", e.latitude, e.longitude))
    } else append("No location available.")
    e.notes?.let { append(" Details: $it") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SosScreen(user: User, viewModel: SosViewModel = viewModel()) {
    val context = LocalContext.current
    val form by viewModel.form.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    var explain by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    LaunchedEffect(user.id) { viewModel.bind(user.id) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { ok -> ok }) {
            denied = false
            viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
        } else { denied = true; viewModel.locationDenied() }
    }

    ScreenColumn("SOS") {
        Text(
            "ResQ sends your request to the ResQ server only. It is not connected to official emergency " +
                "services and help is not guaranteed. If you can, call 112 first.",
            style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = { context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$EMERGENCY_NUMBER"))) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Open dialer: call $EMERGENCY_NUMBER") }
        Text("This only opens the phone app. You must press call yourself.", style = MaterialTheme.typography.bodySmall)

        Button(
            onClick = { confirm = true },
            enabled = form.valid && !form.sending,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828), contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
        ) { Text("SEND SOS", style = MaterialTheme.typography.headlineMedium) }
        form.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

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
            label = { Text("Emergency details (optional)") },
            isError = form.notes.trim().length > MAX_NOTES,
            supportingText = { Text("${form.notes.trim().length}/$MAX_NOTES. Visible to authorised responders.") },
            minLines = 2, modifier = Modifier.fillMaxWidth(),
        )

        Text("Location", style = MaterialTheme.typography.titleMedium)
        val fix = form.fix
        if (fix != null) {
            val age = System.currentTimeMillis() - fix.capturedAtMs
            Text(
                String.format(Locale.US, "%.5f, %.5f", fix.latitude, fix.longitude) +
                    (fix.accuracyM?.let { "\nAccuracy: within about ${it.toInt()} m" } ?: "\nAccuracy unknown") +
                    "\nCaptured: ${time(fix.capturedAtMs)}" +
                    if (age > STALE_LOCATION_MS) "\nThis position is old and may not match where you are now. Update it." else "",
                style = MaterialTheme.typography.bodyMedium)
        } else Text(form.locationMessage ?: "No location attached. The SOS can still be sent without one.")
        if (form.locating) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            OutlinedButton(enabled = !form.locating, onClick = {
                if (PERMISSIONS.any { context.granted(it) }) viewModel.captureLocation(context.granted(Manifest.permission.ACCESS_FINE_LOCATION))
                else explain = true
            }) { Text(if (fix == null) "Add my location" else "Update location") }
            if (fix != null) TextButton(onClick = viewModel::clearLocation) { Text("Remove") }
        }
        if (denied) TextButton(onClick = {
            context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }) { Text("Open app settings") }
        if (fix == null && form.locationMessage?.startsWith("No location") == true) TextButton(onClick = {
            context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }) { Text("Open location settings") }

        HorizontalDivider()
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Your SOS alerts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = viewModel::refreshStatuses) { Text("Refresh") }
        }
        if (alerts.isEmpty()) Text("No SOS alerts sent from this phone.")
        alerts.forEach { e ->
            InfoCard(
                "${deliveryLabel(e)} · ${time(e.createdAtMs)}",
                listOfNotNull(
                    "${e.category.lowercase().replaceFirstChar { it.titlecase() }}, ${e.headcount} people",
                    if (e.latitude != null) "Location attached" else "No location attached",
                    if (e.delivery == Delivery.RECEIVED) rescueLabel(e.rescueStatus) else null,
                    if (e.delivery != Delivery.RECEIVED) e.lastError?.let { "Last attempt: $it" } else null,
                    if (e.delivery == Delivery.PENDING) "ResQ retries automatically when a connection is available." else null,
                ).joinToString("\n"))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                if (e.delivery != Delivery.RECEIVED) OutlinedButton(onClick = { viewModel.retry(e.id) }) { Text("Retry now") }
                OutlinedButton(onClick = {
                    context.open(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).putExtra("sms_body", smsText(e)))
                }) { Text("Text a contact") }
            }
        }
        Text(
            "“Text a contact” opens your messaging app with the details filled in. You choose the " +
                "recipient and press send; carrier charges may apply. Nothing is sent automatically, and " +
                "opening the app does not mean the message was delivered.",
            style = MaterialTheme.typography.bodySmall)
        Text(
            "Nearby-device relay is not available in this version. Without internet or mobile signal an " +
                "SOS stays on this phone until a connection returns.",
            style = MaterialTheme.typography.bodySmall)
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Send SOS?") },
        text = {
            Text("${form.headcount.trim()} people · ${SOS_CATEGORIES.first { it.first == form.category }.second}\n" +
                (if (form.fix != null) "Your location from ${time(form.fix!!.capturedAtMs)} will be included."
                else "No location will be included.") +
                "\nIt is saved on this phone first, then sent to the ResQ server.")
        },
        confirmButton = { TextButton(onClick = { confirm = false; viewModel.confirmSend(user.id) }) { Text("Send SOS") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Attach your location?") },
        text = { Text("ResQ reads your location once, now, and includes it in this SOS. It does not track you.") },
        confirmButton = { TextButton(onClick = { explain = false; permission.launch(PERMISSIONS) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } },
    )
}
