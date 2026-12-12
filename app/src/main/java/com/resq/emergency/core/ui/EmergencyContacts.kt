package com.resq.emergency.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** Bundled with the app, so available without any network or earlier sync. India. */
private val CONTACTS = listOf(
    "112" to "Emergency (all services)", "100" to "Police", "101" to "Fire",
    "108" to "Ambulance", "1078" to "NDMA disaster helpline",
)

/** Opens the system dialer; the user places the call. */
private fun dial(context: Context, number: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No dialer on this device. Call $number from a phone.", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun Call112Button() {
    val context = LocalContext.current
    OutlinedButton(onClick = { dial(context, "112") }, modifier = Modifier.fillMaxWidth()) {
        Text("Emergency: call 112")
    }
}

@Composable
fun EmergencyContacts() {
    val context = LocalContext.current
    Text("Emergency contacts (work offline)", style = MaterialTheme.typography.titleMedium)
    CONTACTS.forEach { (number, label) ->
        OutlinedButton(onClick = { dial(context, number) }, modifier = Modifier.fillMaxWidth()) {
            Text("$label · $number")
        }
    }
}
