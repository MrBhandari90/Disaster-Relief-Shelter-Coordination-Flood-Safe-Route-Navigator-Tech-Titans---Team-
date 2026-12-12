package com.resq.emergency.presentation.community

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.BuildConfig
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.SectionHeader
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.data.Hazard
import com.resq.emergency.data.NearbyEmergencyDetail
import com.resq.emergency.data.currentLocation
import com.resq.emergency.presentation.map.RouteSummary
import com.resq.emergency.presentation.map.addResQLayers
import com.resq.emergency.presentation.map.showEmergencySos
import com.resq.emergency.presentation.map.showHazards
import com.resq.emergency.presentation.map.showRoute
import com.resq.emergency.presentation.map.showUser
import java.util.Locale
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private fun Context.hasLocation(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun lifecycleLabel(status: String): Pair<String, StatusTone> = when (status) {
    "SOS_RECEIVED" -> "SOS Received" to StatusTone.DANGER
    "NEARBY_USERS_NOTIFIED" -> "Nearby Users Notified" to StatusTone.WARNING
    "ASSISTANCE_OFFERED" -> "Assistance Offered" to StatusTone.SAFE
    "RESPONDER_EN_ROUTE" -> "Responder En Route" to StatusTone.SAFE
    "RESPONDER_ARRIVED" -> "Responder Arrived" to StatusTone.SAFE
    "ASSISTANCE_CANCELLED" -> "Assistance Cancelled" to StatusTone.NEUTRAL
    "EMERGENCY_RESOLVED" -> "Emergency Resolved" to StatusTone.NEUTRAL
    else -> status to StatusTone.INFO
}

@Composable
fun NearbyEmergencyScreen(
    sosId: String,
    onBack: () -> Unit,
    vm: NearbyEmergencyViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var myPoint by remember { mutableStateOf<LatLng?>(null) }

    val locLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { res ->
        if (res.values.any { it }) {
            vm.requestRoute(sosId)
        }
    }

    LaunchedEffect(sosId) {
        vm.load(sosId)
        if (context.hasLocation()) {
            val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            currentLocation(context, fine, timeoutMs = 4_000L)?.let { loc ->
                myPoint = LatLng(loc.latitude, loc.longitude)
            }
        }
    }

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
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text("Nearby Emergency", style = MaterialTheme.typography.titleLarge)
            }
            IconButton(onClick = { vm.load(sosId) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh emergency details")
            }
        }

        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        state.error?.let {
            StateBanner(
                tone = StatusTone.DANGER,
                title = "Could not load emergency",
                message = it,
                actionLabel = "Retry",
                onAction = { vm.load(sosId) },
            )
        }

        state.detail?.let { detail ->
            val (statusText, statusTone) = lifecycleLabel(detail.lifecycleStatus)
            val isAccepted = detail.myResponderStatus in setOf("ACCEPTED", "EN_ROUTE", "ARRIVED")
            val isActive = detail.lifecycleStatus !in setOf("EMERGENCY_RESOLVED", "ASSISTANCE_CANCELLED")

            ResQSurfaceCard(tone = StatusTone.DANGER) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${detail.category.lowercase().replaceFirstChar { it.titlecase() }} · ${detail.headcount} person(s)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    StatusBadge(statusText, statusTone)
                }

                Text(
                    String.format(Locale.US, "Approximate straight-line distance: %.2f km", detail.distanceKm),
                    style = MaterialTheme.typography.titleSmall,
                    color = ResQTheme.semantic.danger,
                )
                Text(
                    listOfNotNull(
                        "Requested: ${detail.createdAt.take(16).replace('T', ' ')} UTC",
                        detail.locationFreshnessS?.let { age ->
                            val mins = age / 60
                            val ageText = if (mins > 0) "$mins min ago" else "$age sec ago"
                            "Location age: $ageText" +
                                (if (detail.locationStale) " (stale)" else "") +
                                (if (detail.locationIsLastKnown) " (last known)" else "")
                        },
                        "Community responders offering help: ${detail.respondersCount}/${detail.maxResponders}",
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                detail.notes?.let { notes ->
                    Text(notes, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (!isAccepted && isActive) {
                StateBanner(
                    tone = StatusTone.WARNING,
                    title = "Safety notice before responding",
                    message = detail.safetyWarning,
                )
            }

            // Interactive Map
            val targetLat = detail.latitude ?: detail.approxLatitude
            val targetLon = detail.longitude ?: detail.approxLongitude
            if (targetLat != null && targetLon != null && BuildConfig.MAP_STYLE_URL.isNotBlank()) {
                SectionHeader(if (isAccepted) "Emergency Location Map" else "General Incident Area")
                ResponderMapPreview(
                    detail = detail,
                    myLocation = myPoint,
                    route = state.route,
                    showExactSos = isAccepted && detail.latitude != null && detail.longitude != null,
                )
                if (!isAccepted) {
                    Text(
                        "Exact coordinates unlock after you select \"I Can Help\" so responder privacy and safety limits apply.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Action Controls
            if (isActive) {
                if (!isAccepted) {
                    Button(
                        onClick = { vm.accept(sosId) },
                        enabled = !state.actionBusy && detail.respondersCount < detail.maxResponders,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ResQTheme.semantic.safe,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  I Can Help")
                    }
                    OutlinedButton(
                        onClick = { vm.updateStatus(sosId, "UNABLE_TO_ASSIST") },
                        enabled = !state.actionBusy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Unable to Assist")
                    }
                } else {
                    Button(
                        onClick = {
                            if (context.hasLocation()) {
                                vm.requestRoute(sosId)
                            } else {
                                locLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                            }
                        },
                        enabled = !state.routeLoading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(if (state.routeLoading) "  Calculating route…" else "  View Recommended Route")
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    ) {
                        OutlinedButton(
                            onClick = { vm.updateStatus(sosId, "EN_ROUTE") },
                            enabled = !state.actionBusy && detail.myResponderStatus != "EN_ROUTE",
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("On the way") }
                        OutlinedButton(
                            onClick = { vm.updateStatus(sosId, "ARRIVED") },
                            enabled = !state.actionBusy && detail.myResponderStatus != "ARRIVED",
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Arrived") }
                    }
                    OutlinedButton(
                        onClick = { vm.cancelAssistance(sosId) },
                        enabled = !state.actionBusy,
                        border = BorderStroke(1.dp, ResQTheme.semantic.danger.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("Cancel my assistance", color = ResQTheme.semantic.danger)
                    }
                }
            }

            state.routeError?.let { err ->
                StateBanner(tone = StatusTone.WARNING, title = "Route unavailable", message = err)
            }
            state.route?.let { activeRoute ->
                RouteSummary(activeRoute)
            }

            if (detail.nearbyVerifiedHazards.isNotEmpty()) {
                SectionHeader("Nearby Verified Hazards (${detail.nearbyVerifiedHazards.size})")
                detail.nearbyVerifiedHazards.forEach { hz ->
                    ResQSurfaceCard(tone = StatusTone.DANGER) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(hz.category, style = MaterialTheme.typography.titleSmall)
                            StatusBadge("${hz.severity} · ${String.format(Locale.US, "%.1f km", hz.distanceKm)}", StatusTone.DANGER)
                        }
                        Text(hz.description, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            SectionHeader("Professional Emergency Dispatch")
            Text(
                "Community assistance does not replace professional rescue. Volunteer responders are not verified emergency personnel.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Call112Button()
        }
    }
}

@Composable
private fun ResponderMapPreview(
    detail: NearbyEmergencyDetail,
    myLocation: LatLng?,
    route: com.resq.emergency.data.Route?,
    showExactSos: Boolean,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var style by remember { mutableStateOf<Style?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply {
            onCreate(null)
        }
    }

    DisposableEffect(mapView, lifecycle) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> { mapView.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mapView.getMapAsync { ready ->
            map = ready
            ready.setStyle(Style.Builder().fromUri(BuildConfig.MAP_STYLE_URL)) { loaded ->
                loaded.addResQLayers(density)
                style = loaded
            }
        }
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(style, detail, myLocation, route, showExactSos) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val hazards = detail.nearbyVerifiedHazards.map {
            Hazard(
                id = it.id,
                category = it.category,
                severity = it.severity,
                description = it.description,
                latitude = it.latitude,
                longitude = it.longitude,
                status = "VERIFIED",
                createdAt = "",
                expiresAt = null,
            )
        }
        ready.showHazards(hazards)
        ready.showUser(myLocation?.latitude, myLocation?.longitude)
        ready.showEmergencySos(
            if (showExactSos) detail.latitude else null,
            if (showExactSos) detail.longitude else null,
        )
        ready.showRoute(route)

        val focusLat = (if (showExactSos) detail.latitude else detail.approxLatitude) ?: return@LaunchedEffect
        val focusLon = (if (showExactSos) detail.longitude else detail.approxLongitude) ?: return@LaunchedEffect
        val points = buildList {
            add(LatLng(focusLat, focusLon))
            myLocation?.let { add(it) }
            route?.geometry?.coordinates?.forEach { c -> add(LatLng(c[1], c[0])) }
        }.distinct()
        if (points.size >= 2) {
            map?.animateCamera(LatLngBounds.Builder().includes(points).build().let {
                CameraUpdateFactory.newLatLngBounds(it, (40 * density).toInt())
            })
        } else {
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(focusLat, focusLon), if (showExactSos) 15.0 else 13.0))
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().height(240.dp),
    ) {
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        }
    }
}

