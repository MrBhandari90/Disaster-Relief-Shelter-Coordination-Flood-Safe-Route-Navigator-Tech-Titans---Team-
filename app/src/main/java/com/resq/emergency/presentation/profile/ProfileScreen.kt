package com.resq.emergency.presentation.profile

import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.config.EmergencyConfig
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.InfoCard
import com.resq.emergency.core.ui.ServerConfigCard
import com.resq.emergency.data.User
import com.resq.emergency.data.contacts.ConnectedContactEntity

private data class ContactEditorState(
    val existingId: String? = null,
    val name: String = "",
    val phone: String = "",
    val relationship: String = "",
)

@Composable
fun ProfileScreen(
    user: User,
    onLogout: () -> Unit,
    contactsVm: ConnectedContactsViewModel = viewModel(),
) {
    LaunchedEffect(user.id) { contactsVm.bind(user.id) }
    val contacts by contactsVm.contacts.collectAsStateWithLifecycle()
    val error by contactsVm.error.collectAsStateWithLifecycle()
    var subTab by rememberSaveable { mutableIntStateOf(0) }
    var editor by remember { mutableStateOf<ContactEditorState?>(null) }
    var pendingDelete by remember { mutableStateOf<ConnectedContactEntity?>(null) }
    var pickerNotice by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val pickedName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val pickedPhone = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    val current = editor ?: ContactEditorState()
                    editor = current.copy(
                        name = pickedName.ifBlank { current.name },
                        phone = pickedPhone.ifBlank { current.phone },
                    )
                    pickerNotice = null
                    contactsVm.clearError()
                } else {
                    pickerNotice = "No phone number found for the selected contact."
                }
            } ?: run { pickerNotice = "Could not read the selected contact." }
        }.onFailure {
            pickerNotice = "Could not open the selected contact. Enter details manually."
        }
    }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Account") })
            Tab(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                text = { Text("Connected Contacts (${contacts.size})") },
            )
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            if (subTab == 0) {
                Text("Profile", style = MaterialTheme.typography.headlineMedium)
                InfoCard(user.fullName, "${user.email}\nRole: ${user.role}")
                ServerConfigCard()
                InfoCard(
                    "Connected Contacts (${contacts.size})",
                    "Emergency SMS alerts go to ${EmergencyConfig.HELPLINE_NUMBER} and your ${contacts.size} connected contact(s).",
                ) {
                    OutlinedButton(onClick = { subTab = 1 }, modifier = Modifier.fillMaxWidth()) {
                        Text("Manage Connected Contacts")
                    }
                }
                Text("Unsent SOS alerts and reports stay on this phone after logout. They are sent only after you sign in to this account again.")
                Button(onClick = onLogout) { Text("Log out") }
            } else {
                Text("Connected Contacts", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Trusted people added here receive emergency SMS alerts with your location when you activate SOS. " +
                        "Contacts are stored offline on this device and do not need to install ResQ or create an account.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                InfoCard(
                    EmergencyConfig.HELPLINE_LABEL,
                    "Helpline: ${EmergencyConfig.HELPLINE_NUMBER}\n" +
                        "Included automatically in emergency SOS SMS alerts. This is a project demonstration helpline, " +
                        "not a verified government emergency number. For official emergency dispatch, call ${EmergencyConfig.OFFICIAL_EMERGENCY_NUMBER}.",
                )
                Call112Button()

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Personal contacts (${contacts.size})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Button(onClick = {
                        contactsVm.clearError()
                        pickerNotice = null
                        editor = ContactEditorState()
                    }) {
                        Text("Add Contact")
                    }
                }

                if (contacts.isEmpty()) {
                    InfoCard(
                        "No connected contacts yet",
                        "Add at least one trusted family member or friend manually or from your phone contacts so they receive SMS alerts during an emergency.",
                    )
                } else {
                    contacts.forEach { contact ->
                        val body = listOfNotNull(
                            "Phone: ${contact.phoneNumber}",
                            contact.relationship?.let { "Relationship: $it" },
                        ).joinToString("\n")
                        InfoCard(contact.name, body) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                                OutlinedButton(onClick = {
                                    contactsVm.clearError()
                                    pickerNotice = null
                                    editor = ContactEditorState(
                                        existingId = contact.id,
                                        name = contact.name,
                                        phone = contact.phoneNumber,
                                        relationship = contact.relationship.orEmpty(),
                                    )
                                }) { Text("Edit") }
                                TextButton(onClick = { pendingDelete = contact }) {
                                    Text("Remove", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editor?.let { current ->
        AlertDialog(
            onDismissRequest = {
                contactsVm.clearError()
                editor = null
            },
            title = { Text(if (current.existingId == null) "Add connected contact" else "Edit connected contact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedButton(
                        onClick = {
                            val pickIntent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                            runCatching { contactPicker.launch(pickIntent) }
                                .onFailure { pickerNotice = "No contact picker app available. Enter details manually." }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Select from phone contacts")
                    }
                    pickerNotice?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = current.name,
                        onValueChange = { editor = current.copy(name = it.take(80)); contactsVm.clearError() },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = current.phone,
                        onValueChange = { editor = current.copy(phone = it.take(25)); contactsVm.clearError() },
                        label = { Text("Phone number (e.g. +91 9876543210)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = current.relationship,
                        onValueChange = { editor = current.copy(relationship = it.take(40)) },
                        label = { Text("Relationship (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    contactsVm.save(
                        existingId = current.existingId,
                        name = current.name,
                        phone = current.phone,
                        relationship = current.relationship,
                    ) {
                        editor = null
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    contactsVm.clearError()
                    editor = null
                }) { Text("Cancel") }
            },
        )
    }

    pendingDelete?.let { contact ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove contact?") },
            text = { Text("Remove ${contact.name} (${contact.phoneNumber}) from your emergency contacts?") },
            confirmButton = {
                TextButton(onClick = {
                    contactsVm.remove(contact.id)
                    pendingDelete = null
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}
