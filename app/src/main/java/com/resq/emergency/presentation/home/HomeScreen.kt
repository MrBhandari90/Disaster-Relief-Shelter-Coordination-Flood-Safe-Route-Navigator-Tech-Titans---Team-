package com.resq.emergency.presentation.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.theme.Motion
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.EmergencyContacts
import com.resq.emergency.core.ui.EmptyStateCard
import com.resq.emergency.core.ui.ResQBrandMark
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.SectionHeader
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.core.ui.UserFriendlyStatus
import com.resq.emergency.data.NearbyEmergencySummary
import com.resq.emergency.data.Shelter
import com.resq.emergency.domain.assistant.KnowledgeBase
import com.resq.emergency.presentation.shelters.SheltersViewModel
import java.util.Locale

private data class QuickActionItem(
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenShelters: () -> Unit,
    onOpenMap: () -> Unit = onOpenShelters,
    onOpenSos: () -> Unit = {},
    onOpenAssistant: () -> Unit = {},
    onOpenReport: () -> Unit = {},
    onOpenContacts: () -> Unit = {},
    onOpenNearbyEmergency: (String) -> Unit = {},
    nearbyEmergencies: List<NearbyEmergencySummary> = emptyList(),
    verifiedHazardCount: Int = 0,
    pendingAlertsCount: Int = 0,
    failedAlertsCount: Int = 0,
    viewModel: HomeViewModel = viewModel(),
    sheltersViewModel: SheltersViewModel = viewModel(),
) {
    val online by viewModel.isOnline.collectAsStateWithLifecycle()
    val health by viewModel.backendHealth.collectAsStateWithLifecycle()
    val checking by viewModel.isChecking.collectAsStateWithLifecycle()
    val shelterState by sheltersViewModel.state.collectAsStateWithLifecycle()

    val conn = UserFriendlyStatus.connectionState(online, health)
    val reducedMotion = Motion.reducedMotion()
    var showAlertSheet by remember { mutableStateOf(false) }
    var showGuidelines by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val knowledgeBase = remember(context) {
        runCatching {
            context.assets.open("assistant/knowledge.json").bufferedReader().use { KnowledgeBase.parse(it.readText()) }
        }.getOrNull()
    }

    val alertState = when {
        failedAlertsCount > 0 -> Triple(
            StatusTone.DANGER,
            "Alert delivery needs attention",
            "$failedAlertsCount emergency message(s) could not sync automatically. Open SOS to review or retry.",
        )
        health?.connected == false || online == false -> Triple(
            StatusTone.WARNING,
            "Alert updates unavailable",
            "Live alert feed is currently offline. Offline SOS, SMS alerts, and saved shelters remain ready.",
        )
        verifiedHazardCount > 0 -> Triple(
            StatusTone.WARNING,
            "Disaster advisory",
            "$verifiedHazardCount verified hazard report(s) are marked on the map. Review routes before travelling.",
        )
        health?.connected == true -> Triple(
            StatusTone.INFO,
            "No active alerts",
            "Live services connected. Check the map for local updates before travelling.",
        )
        else -> Triple(
            StatusTone.NEUTRAL,
            "Checking alert status",
            "Confirming live emergency updates.",
        )
    }

    val quickActions = listOf(
        QuickActionItem("Find Shelter", "Open directory", Icons.Rounded.Home, onOpenShelters),
        QuickActionItem("Safe Route", "Plan on map", Icons.Rounded.Place, onOpenMap),
        QuickActionItem("Report Hazard", "Pin location", Icons.Rounded.AddCircle, onOpenReport),
        QuickActionItem("Assistant", "Offline guidance", Icons.Rounded.Face, onOpenAssistant),
        QuickActionItem("Emergency Contacts", "Manage SMS list", Icons.Rounded.Phone, onOpenContacts),
        QuickActionItem("Safety Guidelines", "NDMA reference", Icons.Rounded.Info) { showGuidelines = true },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                ResQBrandMark(size = 40.dp)
                Column {
                    Text(
                        "ResQ",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "Emergency Response",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                AnimatedContent(
                    targetState = conn.badge to conn.tone,
                    transitionSpec = {
                        fadeIn(tween(if (reducedMotion) 0 else Motion.FAST_MS)) togetherWith
                            fadeOut(tween(if (reducedMotion) 0 else Motion.FAST_MS))
                    },
                    label = "connection_badge",
                ) { (badge, tone) ->
                    StatusBadge(label = badge, tone = tone)
                }
                IconButton(
                    onClick = { showAlertSheet = true },
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = "View alert status summary" },
                ) {
                    Icon(
                        Icons.Rounded.Notifications,
                        contentDescription = null,
                        tint = if (failedAlertsCount > 0 || pendingAlertsCount > 0) {
                            ResQTheme.semantic.warning
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }

        // Emergency Status Panel
        StateBanner(
            tone = alertState.first,
            title = alertState.second,
            message = alertState.third,
            actionLabel = when {
                health?.connected == false && online != false -> "Retry"
                verifiedHazardCount > 0 -> "View map"
                else -> null
            },
            onAction = when {
                health?.connected == false && online != false -> ({ viewModel.retryConnection() })
                verifiedHazardCount > 0 -> onOpenMap
                else -> null
            },
        )
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (nearbyEmergencies.isNotEmpty()) {
            val active = nearbyEmergencies.first()
            StateBanner(
                tone = StatusTone.DANGER,
                title = "Emergency SOS Nearby",
                message = String.format(
                    Locale.US,
                    "A person ~%.1f km away needs help (%d total active). Tap to view details and offer assistance.",
                    active.distanceKm,
                    nearbyEmergencies.size,
                ),
                actionLabel = "View Emergency",
                onAction = { onOpenNearbyEmergency(active.sosId) },
            )
        }

        // Prominent Emergency SOS Action
        Surface(
            onClick = onOpenSos,
            shape = MaterialTheme.shapes.large,
            color = ResQTheme.semantic.danger,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 84.dp)
                .semantics { contentDescription = "Activate Emergency SOS. Sends SMS and location alert." },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.m, vertical = Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Rounded.Warning,
                        contentDescription = null,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "EMERGENCY SOS",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Tap to review location and notify contacts & helpline via SMS",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                    )
                }
            }
        }

        // Quick Actions 2x3 Grid
        SectionHeader("Quick Actions")
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            quickActions.chunked(2).forEach { pair ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    pair.forEach { action ->
                        QuickActionTile(
                            item = action,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        // Nearby / Available Shelters
        SectionHeader(
            title = "Available Shelters",
            actionLabel = "See all",
            onAction = onOpenShelters,
        )
        when {
            shelterState.loading && shelterState.items.isEmpty() -> {
                ResQSurfaceCard {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        "Loading shelter directory…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            shelterState.items.isEmpty() -> {
                EmptyStateCard(
                    icon = Icons.Rounded.Home,
                    title = "No shelter data saved",
                    description = "Connect once to download the shelter directory for offline viewing.",
                    actionLabel = "Retry",
                    onAction = sheltersViewModel::refresh,
                )
            }
            else -> {
                val preview = shelterState.items
                    .sortedByDescending { it.isOpen }
                    .take(3)
                preview.forEach { shelter ->
                    NearbyShelterCard(shelter = shelter, onNavigate = onOpenMap)
                }
            }
        }

        // National Helplines (work offline)
        EmergencyContacts()
    }

    if (showAlertSheet) {
        AlertDialog(
            onDismissRequest = { showAlertSheet = false },
            title = { Text("Service & Alert Status") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    StatusBadge(label = conn.badge, tone = conn.tone)
                    Text(conn.title, style = MaterialTheme.typography.titleSmall)
                    Text(conn.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (pendingAlertsCount > 0) {
                        Text(
                            "$pendingAlertsCount item(s) saved locally and waiting for connection.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (failedAlertsCount > 0) {
                        Text(
                            "$failedAlertsCount item(s) require manual review in SOS or Report.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ResQTheme.semantic.danger,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.retryConnection() },
                    enabled = !checking,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("  Refresh")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAlertSheet = false }) { Text("Close") }
            },
        )
    }

    if (showGuidelines) {
        ModalBottomSheet(onDismissRequest = { showGuidelines = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.m, vertical = Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                Text("Safety Guidelines (Offline)", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Reviewed disaster guidance bundled for offline reference. Call 112 for immediate rescue dispatch.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val entries = knowledgeBase?.usable.orEmpty()
                if (entries.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Rounded.Info,
                        title = "Safety guides in Assistant",
                        description = "Open the offline Assistant to browse emergency steps by topic.",
                        actionLabel = "Open Assistant",
                        onAction = {
                            showGuidelines = false
                            onOpenAssistant()
                        },
                    )
                } else {
                    entries.take(5).forEach { entry ->
                        ResQSurfaceCard {
                            Text(entry.title, style = MaterialTheme.typography.titleSmall)
                            entry.steps.take(3).forEach { step ->
                                Text("• $step", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            showGuidelines = false
                            onOpenAssistant()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Ask Offline Assistant") }
                }
                Spacer(Modifier.height(Spacing.l))
            }
        }
    }
}

@Composable
private fun QuickActionTile(item: QuickActionItem, modifier: Modifier = Modifier) {
    Surface(
        onClick = item.onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .heightIn(min = 76.dp)
            .semantics { contentDescription = "${item.label}: ${item.subtitle}" },
    ) {
        Column(
            modifier = Modifier.padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                item.label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NearbyShelterCard(shelter: Shelter, onNavigate: () -> Unit) {
    val bedsText = shelter.resources.beds?.let { "${it.available}/${it.total} beds open" } ?: "Capacity unreported"
    ResQSurfaceCard(tone = if (shelter.isOpen) StatusTone.SAFE else StatusTone.NEUTRAL) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    shelter.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        shelter.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            StatusBadge(
                label = if (shelter.isOpen) "Open" else "Closed",
                tone = if (shelter.isOpen) StatusTone.SAFE else StatusTone.NEUTRAL,
                icon = null,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text(bedsText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                if (shelter.isDemo) {
                    StatusBadge("Sample", StatusTone.INFO, icon = null)
                }
            }
            OutlinedButton(
                onClick = onNavigate,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("  Map")
            }
        }
    }
}
