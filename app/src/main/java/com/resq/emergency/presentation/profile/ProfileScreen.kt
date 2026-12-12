package com.resq.emergency.presentation.profile

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.BuildConfig
import com.resq.emergency.core.config.EmergencyConfig
import com.resq.emergency.core.theme.Motion
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.EmptyStateCard
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.SectionHeader
import com.resq.emergency.core.ui.ServerConfigCard
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.ui.UserFriendlyStatus
import com.resq.emergency.data.User
import com.resq.emergency.data.community.EmergencyNotificationHelper
import com.resq.emergency.data.contacts.ConnectedContactEntity
import com.resq.emergency.data.userMessage
import java.util.Locale
import kotlinx.coroutines.launch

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
    initialTab: Int = 0,
    onOpenNearbyEmergency: (String) -> Unit = {},
    contactsVm: ConnectedContactsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val app = context.applicationContext as ResQApplication
    val scope = rememberCoroutineScope()
    LaunchedEffect(user.id) {
        contactsVm.bind(user.id)
        app.community.bindUser(user.id)
        app.community.refreshAvailability()
        app.community.refreshActiveEmergencies()
    }
    val contacts by contactsVm.contacts.collectAsStateWithLifecycle()
    val error by contactsVm.error.collectAsStateWithLifecycle()
    val availability by app.community.availability.collectAsStateWithLifecycle()
    val nearbyAlerts by app.community.activeEmergencies.collectAsStateWithLifecycle()
    var subTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }
    var editor by remember { mutableStateOf<ContactEditorState?>(null) }
    var pendingDelete by remember { mutableStateOf<ConnectedContactEntity?>(null) }
    var pickerNotice by remember { mutableStateOf<String?>(null) }
    var showDeveloperSettings by rememberSaveable { mutableStateOf(false) }
    var communityBusy by remember { mutableStateOf(false) }
    var communityStatusMsg by remember { mutableStateOf<String?>(null) }
    var hasNotifPerm by remember { mutableStateOf(EmergencyNotificationHelper.hasNotificationPermission(context)) }
    var hasLocPerm by remember { mutableStateOf(app.community.hasLocationPermission()) }

    val alertsEnabled = availability?.alertsEnabled ?: app.community.prefs.alertsEnabled(user.id)
    val availableToAssist = availability?.availableToAssist ?: app.community.prefs.availableToAssist(user.id)

    fun saveCommunityToggles(nextAlerts: Boolean, nextAssist: Boolean) {
        scope.launch {
            communityBusy = true
            communityStatusMsg = null
            app.community.updatePreferences(user.id, nextAlerts, nextAssist).onFailure { err ->
                communityStatusMsg = err.userMessage()
            }
            communityBusy = false
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPerm = granted
        if (granted && alertsEnabled) {
            saveCommunityToggles(true, availableToAssist)
        }
    }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        hasLocPerm = res.values.any { it } || app.community.hasLocationPermission()
        if (hasLocPerm && alertsEnabled) {
            saveCommunityToggles(true, availableToAssist)
        }
    }
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        val projection = arrayOf(
            android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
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

    val isDark = isSystemInDarkTheme()
    val fontScale = LocalDensity.current.fontScale
    val reducedMotion = Motion.reducedMotion()

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = subTab, containerColor = MaterialTheme.colorScheme.surface) {
            Tab(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                text = { Text("Account") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            Tab(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                text = { Text("Contacts (${contacts.size})") },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            if (subTab == 0) {
                Text(
                    "Account & Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )

                // Personal Information
                SectionHeader("Personal Information")
                ResQSurfaceCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(user.fullName, style = MaterialTheme.typography.titleMedium)
                            Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusBadge(UserFriendlyStatus.friendlyRole(user.role), StatusTone.INFO, icon = null)
                    }
                }

                // Emergency Settings
                SectionHeader("Emergency Settings")
                ResQSurfaceCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Connected Contacts", style = MaterialTheme.typography.titleSmall)
                        StatusBadge(
                            label = if (contacts.isEmpty()) "None added" else "${contacts.size} active",
                            tone = if (contacts.isEmpty()) StatusTone.WARNING else StatusTone.SAFE,
                            icon = null,
                        )
                    }
                    Text(
                        "Emergency SOS alerts are sent by SMS to ${EmergencyConfig.HELPLINE_NUMBER} and ${contacts.size} trusted contact(s).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { subTab = 1 },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Phone, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("  Manage connected contacts")
                    }
                }

                // Community Assistance
                SectionHeader("Community Assistance")
                ResQSurfaceCard {
                    val pushReady = app.community.isFirebaseConfigured() && (availability?.hasFcmToken == true)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Enable Nearby Emergency Alerts", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Receive alerts when someone within 2 km sends SOS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = alertsEnabled,
                            enabled = !communityBusy,
                            onCheckedChange = { enabled ->
                                if (enabled && !hasLocPerm) {
                                    locLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        ),
                                    )
                                }
                                if (enabled && !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                saveCommunityToggles(enabled, if (enabled) availableToAssist else false)
                            },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Available to Assist", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Let ResQ prioritize notifying you as a nearby volunteer.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = availableToAssist,
                            enabled = !communityBusy && alertsEnabled,
                            onCheckedChange = { assist ->
                                saveCommunityToggles(alertsEnabled, assist)
                            },
                        )
                    }
                    if (communityBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    communityStatusMsg?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PreferenceRow("Notification permission", if (hasNotifPerm) "Granted" else "Not granted")
                    if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("  Allow emergency notifications")
                        }
                    }
                    PreferenceRow("Location permission", if (hasLocPerm) "Granted" else "Not granted")
                    if (!hasLocPerm) {
                        OutlinedButton(
                            onClick = {
                                locLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Allow location for nearby alerts") }
                    }
                    PreferenceRow(
                        "Push alerts service",
                        when {
                            !app.community.isFirebaseConfigured() -> "App push setup pending"
                            pushReady -> "Ready"
                            else -> "Waiting to register"
                        },
                    )
                    Text(
                        "Privacy: Approximate location is shared only while nearby alerts are enabled, retained briefly for proximity matching, and removed immediately when you turn alerts off. Exact SOS locations are never shown publicly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (nearbyAlerts.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        nearbyAlerts.forEach { em ->
                            OutlinedButton(
                                onClick = { onOpenNearbyEmergency(em.sosId) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                border = BorderStroke(1.dp, ResQTheme.semantic.danger.copy(alpha = 0.5f)),
                            ) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = ResQTheme.semantic.danger, modifier = Modifier.size(16.dp))
                                Text(
                                    String.format(Locale.US, "  Active Nearby SOS (~%.1f km)", em.distanceKm),
                                    color = ResQTheme.semantic.danger,
                                )
                            }
                        }
                    }
                }

                // Application Preferences
                SectionHeader("Application Preferences")
                ResQSurfaceCard {
                    PreferenceRow("Theme appearance", if (isDark) "Dark (System)" else "Light (System)")
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PreferenceRow(
                        "Accessibility & motion",
                        "Font ${(fontScale * 100).toInt()}% · " + if (reducedMotion) "Reduced motion" else "Standard motion",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("  Notifications & device permissions")
                    }
                }

                // Support & Information
                SectionHeader("Support & Information")
                ResQSurfaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                        Text("About ResQ (v${BuildConfig.VERSION_NAME})", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        "Offline-ready emergency companion providing SMS SOS, local shelter directory, hazard mapping, and offline safety guidance. " +
                            "For life-threatening emergencies, always contact official emergency dispatch at 112.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Developer Settings (authorized dev/admin environments only; collapsed by default)
                if (UserFriendlyStatus.isDeveloperAuthorized(user)) {
                    SectionHeader("Developer Settings")
                    ResQSurfaceCard {
                        Surface(
                            onClick = { showDeveloperSettings = !showDeveloperSettings },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                                    Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("Server & Tunnel Connection", style = MaterialTheme.typography.titleSmall)
                                }
                                Icon(
                                    if (showDeveloperSettings) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (showDeveloperSettings) "Collapse developer settings" else "Expand developer settings",
                                )
                            }
                        }
                        AnimatedVisibility(visible = showDeveloperSettings) {
                            Column(Modifier.padding(top = Spacing.s)) {
                                ServerConfigCard()
                            }
                        }
                    }
                }

                // Sign Out
                ResQSurfaceCard {
                    Text(
                        "Queued alerts stay stored safely on this phone after sign out and sync only when you sign back into this account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onLogout,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        border = BorderStroke(1.dp, ResQTheme.semantic.danger.copy(alpha = 0.5f)),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null, tint = ResQTheme.semantic.danger, modifier = Modifier.size(18.dp))
                        Text("  Sign out", color = ResQTheme.semantic.danger, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Text(
                    "Connected Contacts",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                StateBanner(
                    tone = StatusTone.INFO,
                    title = "Offline SMS emergency network",
                    message = "People listed here receive SMS alerts with your coordinates when SOS is activated, even without installing ResQ.",
                )

                ResQSurfaceCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(EmergencyConfig.HELPLINE_LABEL, style = MaterialTheme.typography.titleSmall)
                        StatusBadge("Included in SOS", StatusTone.DANGER, icon = null)
                    }
                    Text(
                        "Helpline number: ${EmergencyConfig.HELPLINE_NUMBER}\n" +
                            "Project helpline included automatically in emergency SMS alerts. For official rescue dispatch, call ${EmergencyConfig.OFFICIAL_EMERGENCY_NUMBER}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Call112Button()
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Trusted Contacts (${contacts.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Button(
                        onClick = {
                            contactsVm.clearError()
                            pickerNotice = null
                            editor = ContactEditorState()
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("  Add contact")
                    }
                }

                if (contacts.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Rounded.Phone,
                        title = "No connected contacts yet",
                        description = "Add at least one family member or trusted friend so emergency SMS alerts reach them immediately.",
                    )
                } else {
                    contacts.forEach { contact ->
                        ResQSurfaceCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Person,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(contact.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            contact.phoneNumber,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        contact.relationship?.let {
                                            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                                        }
                                    }
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            contactsVm.clearError()
                                            pickerNotice = null
                                            editor = ContactEditorState(
                                                existingId = contact.id,
                                                name = contact.name,
                                                phone = contact.phoneNumber,
                                                relationship = contact.relationship.orEmpty(),
                                            )
                                        },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "Edit ${contact.name}")
                                    }
                                    IconButton(
                                        onClick = { pendingDelete = contact },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Remove ${contact.name}", tint = ResQTheme.semantic.danger)
                                    }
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
            title = { Text(if (current.existingId == null) "Add emergency contact" else "Edit emergency contact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedButton(
                        onClick = {
                            val pickIntent = Intent(
                                Intent.ACTION_PICK,
                                android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            )
                            runCatching { contactPicker.launch(pickIntent) }
                                .onFailure { pickerNotice = "No contact picker app available. Enter details manually." }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("Choose from phone contacts")
                    }
                    pickerNotice?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = current.name,
                        onValueChange = { editor = current.copy(name = it.take(80)); contactsVm.clearError() },
                        label = { Text("Full name") },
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
                }) { Text("Remove", color = ResQTheme.semantic.danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PreferenceRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
