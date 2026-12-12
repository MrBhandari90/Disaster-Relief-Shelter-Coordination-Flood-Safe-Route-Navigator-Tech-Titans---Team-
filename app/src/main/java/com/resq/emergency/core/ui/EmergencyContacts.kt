package com.resq.emergency.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing

private data class HelplineEntry(val number: String, val label: String, val icon: ImageVector)

/** Bundled with the app, so available without any network or earlier sync. India. */
private val CONTACTS = listOf(
    HelplineEntry("112", "Emergency (All services)", Icons.Rounded.Notifications),
    HelplineEntry("100", "Police", Icons.Rounded.Phone),
    HelplineEntry("101", "Fire", Icons.Rounded.Warning),
    HelplineEntry("108", "Ambulance", Icons.Rounded.Call),
    HelplineEntry("1078", "NDMA Disaster Helpline", Icons.Rounded.Call),
)

/** Opens the system dialer; the user places the call. */
private fun dial(context: Context, number: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No dialer on this device. Call $number from a phone.", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun Call112Button(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Button(
        onClick = { dial(context, "112") },
        colors = ButtonDefaults.buttonColors(
            containerColor = ResQTheme.semantic.danger,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .semantics { contentDescription = "Open phone dialer to call 112 emergency services" },
    ) {
        Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            "  Call 112 (Emergency Services)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun EmergencyContacts() {
    val context = LocalContext.current
    ResQSurfaceCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("National Helplines", style = MaterialTheme.typography.titleMedium)
            StatusBadge("Works offline", StatusTone.INFO, icon = null)
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            CONTACTS.forEach { entry ->
                OutlinedButton(
                    onClick = { dial(context, entry.number) },
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Dial ${entry.label}, ${entry.number}" },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                        ) {
                            Icon(
                                entry.icon,
                                contentDescription = null,
                                tint = if (entry.number == "112") ResQTheme.semantic.danger else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(entry.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                entry.number,
                                modifier = Modifier.padding(horizontal = Spacing.s, vertical = 2.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}
