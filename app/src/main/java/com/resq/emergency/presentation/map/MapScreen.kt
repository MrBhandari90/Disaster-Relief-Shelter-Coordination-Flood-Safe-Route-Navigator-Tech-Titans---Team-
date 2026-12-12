package com.resq.emergency.presentation.map

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.BuildConfig
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.theme.Motion
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.EmptyStateCard
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.data.NearbyEmergencyDetail
import com.resq.emergency.data.Shelter
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.offline.HAZARD_STALE_MS
import com.resq.emergency.data.offline.ROUTE_STALE_MS
import com.resq.emergency.data.offline.SHELTER_STALE_MS
import com.resq.emergency.data.offline.isStale
import com.resq.emergency.presentation.hazards.HazardViewModel
import com.resq.emergency.presentation.hazards.categoryLabel
import com.resq.emergency.presentation.hazards.details
import com.resq.emergency.presentation.hazards.severityLabel
import com.resq.emergency.presentation.hazards.statusLabel
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private val PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_COARSE_LOCATION,
    Manifest.permission.ACCESS_FINE_LOCATION,
)

private sealed interface RouteTarget {
    data object Nearest : RouteTarget
    data class ToShelter(val shelter: Shelter) : RouteTarget
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapScreen(
    userId: String,
    onOpenShelters: () -> Unit,
    hazards: HazardViewModel,
    onReportHazard: () -> Unit,
    onPinFinished: () -> Unit,
    onOpenNearbyEmergency: (String) -> Unit = {},
    viewModel: MapViewModel = viewModel(),
    routes: RouteViewModel = viewModel(),
) {
    val context = LocalContext.current
    val app = context.applicationContext as ResQApplication
    val density = LocalDensity.current.density
    val state by viewModel.state.collectAsStateWithLifecycle()
    val routeState by routes.state.collectAsStateWithLifecycle()
    val route = routeState.route
    LaunchedEffect(userId) { routes.bind(userId) }
    val hazardState by hazards.map.collectAsStateWithLifecycle()
    val form by hazards.form.collectAsStateWithLifecycle()
    val nearbyEmergencies by app.community.activeEmergencies.collectAsStateWithLifecycle()
    var activeAcceptedDetail by remember { mutableStateOf<NearbyEmergencyDetail?>(null) }
    val acceptedSummary = nearbyEmergencies.firstOrNull {
        it.myResponderStatus in setOf("ACCEPTED", "EN_ROUTE", "ARRIVED")
    }
    LaunchedEffect(acceptedSummary?.sosId) {
        activeAcceptedDetail = acceptedSummary?.let {
            runCatching { app.community.emergencyDetail(it.sosId) }.getOrNull()
        }
    }
    var tappedHazards by remember { mutableStateOf<List<String>>(emptyList()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var askRouteFor by remember { mutableStateOf<RouteTarget?>(null) }
    var pendingRouteTarget by remember { mutableStateOf<RouteTarget?>(null) }
    var showPack by remember { mutableStateOf(false) }
    var showLegend by rememberSaveable { mutableStateOf(false) }
    var openSheltersOnly by rememberSaveable { mutableStateOf(false) }
    var headcount by remember { mutableStateOf("") }
    val styleUrl = BuildConfig.MAP_STYLE_URL
    val reducedMotion = Motion.reducedMotion()
    val animMs = if (reducedMotion) 0 else Motion.NORMAL_MS

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var view by remember { mutableStateOf<MapView?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var tilesFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    // The position stays in memory on this screen only: never saved, logged or sent.
    var me by remember { mutableStateOf<LatLng?>(null) }
    var locationMessage by remember { mutableStateOf<String?>(null) }
    var denied by remember { mutableStateOf(false) }
    var explain by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf<Job?>(null) }

    val visibleShelters = remember(state.shelters, openSheltersOnly) {
        if (openSheltersOnly) state.shelters.filter { it.isOpen } else state.shelters
    }

    fun locate() {
        locating?.cancel()
        locating = scope.launch {
            denied = false
            locationMessage = "Finding your current location…"
            val fine = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
            val fix = currentLocation(context, fine)
            if (fix == null) {
                me = null
                locationMessage = "Location unavailable. Turn on device location services."
            } else {
                val point = LatLng(fix.latitude, fix.longitude)
                me = point
                locationMessage = (if (fine) "GPS fixed" else "Approximate location") +
                    (if (fix.hasAccuracy()) " (±${fix.accuracy.toInt()} m)" else "")
                map?.animateCamera(CameraUpdateFactory.newLatLngZoom(point, if (fine) 14.0 else 11.0))
            }
        }
    }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) locate() else {
            denied = true
            locationMessage = "Location permission denied. Map and shelters still work offline."
        }
    }

    fun fitShelters() {
        val points = visibleShelters.filter { it.hasValidLocation }
            .map { LatLng(it.latitude!!, it.longitude!!) }.distinct()
        val update = when (points.size) {
            0 -> return
            1 -> CameraUpdateFactory.newLatLngZoom(points.first(), 13.0)
            else -> CameraUpdateFactory.newLatLngBounds(
                LatLngBounds.Builder().includes(points).build(), (48 * density).toInt(),
            )
        }
        map?.animateCamera(update)
    }

    val routePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val target = pendingRouteTarget
        pendingRouteTarget = null
        if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            routes.find(parseHeadcount(headcount), (target as? RouteTarget.ToShelter)?.shelter?.id)
        } else {
            denied = true
            routes.fail("A route needs precise location permission. No route was calculated.")
        }
    }

    LaunchedEffect(routeState.origin) {
        if (routeState.savedAt == null) {
            routeState.origin?.let { (latitude, longitude) -> me = LatLng(latitude, longitude) }
        }
    }
    LaunchedEffect(style, route) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        ready.showRoute(route)
        if (route == null || routes.fittedRoute == route.calculatedAt) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        val points = route.geometry.coordinates.map { LatLng(it[1], it[0]) }.distinct()
        map?.animateCamera(
            if (points.size < 2) CameraUpdateFactory.newLatLngZoom(points.first(), 16.0)
            else CameraUpdateFactory.newLatLngBounds(
                LatLngBounds.Builder().includes(points).build(), (48 * density).toInt(),
            ),
        )
        routes.fittedRoute = route.calculatedAt
    }

    LaunchedEffect(Unit) { viewModel.refresh() }

    LaunchedEffect(map) {
        val current = map ?: return@LaunchedEffect
        val load = {
            val b = current.projection.visibleRegion.latLngBounds
            hazards.load(b.latitudeSouth, b.latitudeNorth, b.longitudeWest, b.longitudeEast)
        }
        current.addOnCameraIdleListener(load)
        load()
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(30_000)
                hazards.poll()
                viewModel.refresh()
            }
        }
    }
    LaunchedEffect(hazardState.revision) {
        val revision = hazardState.revision ?: return@LaunchedEffect
        val used = routes.state.value.route?.safety?.hazardRevision
        if (used != null && used != revision) routes.recalculate()
    }
    LaunchedEffect(state.fetchedAt, state.fromCache) {
        if (!state.fromCache && state.fetchedAt != null) routes.checkDestination(state.shelters)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (locating?.isActive == true) locationMessage = null
        locating?.cancel()
        if (routeState.loading) routes.clear()
    }

    DisposableEffect(view) {
        val current = view
        val listener = MapView.OnDidFailLoadingMapListener { tilesFailed = true }
        current?.addOnDidFailLoadingMapListener(listener)
        onDispose { current?.removeOnDidFailLoadingMapListener(listener) }
    }
    LaunchedEffect(map, attempt) {
        tilesFailed = false
        style = null
        map?.setStyle(Style.Builder().fromUri(styleUrl)) {
            it.addResQLayers(density)
            tilesFailed = false
            style = it
        }
    }
    LaunchedEffect(style, visibleShelters) { style?.takeIf { it.isFullyLoaded }?.showShelters(visibleShelters) }
    LaunchedEffect(style, state.shelters, state.selectedIds) {
        val highlighted = state.shelters.filter { it.id in state.selectedIds }
        style?.takeIf { it.isFullyLoaded }?.showSelectedShelters(highlighted)
    }
    LaunchedEffect(style, hazardState.items) { style?.takeIf { it.isFullyLoaded }?.showHazards(hazardState.items) }
    LaunchedEffect(style, form.pinDraft, form.place, form.pinMode) {
        val point = if (form.pinMode) form.pinDraft else form.place?.takeIf { !it.fromGps }
        style?.takeIf { it.isFullyLoaded }?.showPin(point?.latitude, point?.longitude)
    }
    LaunchedEffect(style, me) { style?.takeIf { it.isFullyLoaded }?.showUser(me?.latitude, me?.longitude) }
    LaunchedEffect(style, activeAcceptedDetail) {
        style?.takeIf { it.isFullyLoaded }?.showEmergencySos(
            activeAcceptedDetail?.latitude,
            activeAcceptedDetail?.longitude,
        )
    }

    val sheltersStale = state.fetchedAt?.let { isStale(it, System.currentTimeMillis(), SHELTER_STALE_MS) } == true
    val hazardsStale = hazardState.loadedAt?.let { isStale(it, System.currentTimeMillis(), HAZARD_STALE_MS) } == true
    val anyFromCache = state.fromCache || hazardState.fromCache

    val selected = state.shelters.filter { it.id in state.selectedIds }
    val tapped = hazardState.items.filter { it.id in tappedHazards }
    val hasSheetContent = selected.isNotEmpty() || tapped.isNotEmpty() || route != null

    Box(Modifier.fillMaxSize()) {
        // Edge-to-Edge Map Canvas
        if (styleUrl.isBlank()) {
            Box(Modifier.fillMaxSize().padding(Spacing.m), contentAlignment = Alignment.Center) {
                EmptyStateCard(
                    icon = Icons.Rounded.Place,
                    title = "Map unavailable",
                    description = "No map style is configured. Open the shelter directory to view shelters.",
                    actionLabel = "Open shelter directory",
                    onAction = onOpenShelters,
                )
            }
        } else {
            CrisisMap(
                modifier = Modifier.fillMaxSize(),
                viewModel = viewModel,
                onHazardsTapped = { tappedHazards = it },
                onMapTapped = { point -> hazards.movePin(point.latitude, point.longitude) },
            ) { readyView, readyMap ->
                view = readyView
                map = readyMap
            }
            if (tilesFailed) {
                Surface(
                    Modifier.align(Alignment.Center).padding(Spacing.l),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        Modifier.padding(Spacing.m),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.s),
                    ) {
                        Text("Map tiles unavailable", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Shelters and routes can still load once connected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { attempt++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Retry map") }
                    }
                }
            } else if (style == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }

        // Top Floating Control Bar + Legend
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = Spacing.s, vertical = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(horizontal = Spacing.s, vertical = 6.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            when {
                                state.loading || hazardState.loading -> StatusBadge("Updating", StatusTone.INFO, icon = null)
                                anyFromCache || sheltersStale || hazardsStale -> StatusBadge("Saved · May be outdated", StatusTone.WARNING, icon = null)
                                state.error != null || hazardState.error != null -> StatusBadge("Offline", StatusTone.NEUTRAL, icon = null)
                                else -> StatusBadge("Live map", StatusTone.SAFE, icon = null)
                            }
                            FilterChip(
                                selected = openSheltersOnly,
                                onClick = { openSheltersOnly = !openSheltersOnly },
                                label = { Text("Open only") },
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showLegend = !showLegend },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.Info, contentDescription = "Toggle map legend")
                            }
                            IconButton(
                                onClick = {
                                    viewModel.refresh()
                                    hazards.reload()
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh map data")
                            }
                            IconButton(
                                onClick = onOpenShelters,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "Open shelter list")
                            }
                        }
                    }

                    AnimatedVisibility(visible = showLegend) {
                        Column(Modifier.padding(top = Spacing.xs, bottom = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                listOf(
                                    Marker.USER to "You",
                                    Marker.OPEN to "Open shelter",
                                    Marker.CLOSED to "Closed",
                                    Marker.HAZARD_VERIFIED to "Verified hazard",
                                    Marker.HAZARD_PENDING to "Unconfirmed report",
                                    Marker.SOS to "Accepted SOS",
                                ).forEach { (marker, label) ->
                                    val icon = remember(marker, density) { markerBitmap(marker, density).asImageBitmap() }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Image(icon, null, Modifier.size(18.dp))
                                        Text(label, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            Text(
                                "Unconfirmed reports are displayed for awareness and are not used for routing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            activeAcceptedDetail?.let { detail ->
                StateBanner(
                    tone = StatusTone.DANGER,
                    title = "Active Community Response",
                    message = "You accepted ${detail.category.lowercase()} assistance (${detail.headcount} person(s)).",
                    actionLabel = "Open details & route",
                    onAction = { onOpenNearbyEmergency(detail.sosId) },
                )
            }

            if (form.pinMode) {
                StateBanner(
                    tone = StatusTone.INFO,
                    title = if (form.pinDraft == null) "Tap the map to pin the hazard" else "Pin placed on map",
                    message = "Tap elsewhere to adjust the hazard coordinates.",
                    actionLabel = if (form.pinDraft != null) "Use this pin" else "Cancel",
                    onAction = {
                        if (form.pinDraft != null) {
                            hazards.confirmPin()
                            onPinFinished()
                        } else {
                            hazards.cancelPin()
                            onPinFinished()
                        }
                    },
                )
            }

            locationMessage?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.s, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (denied) {
                            TextButton(onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                                )
                            }) { Text("Settings") }
                        }
                        IconButton(onClick = { locationMessage = null }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss location notice", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (routeState.loading) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Calculating route…", style = MaterialTheme.typography.labelMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }

            routeState.error?.let { err ->
                StateBanner(
                    tone = StatusTone.DANGER,
                    title = "Route unavailable",
                    message = err,
                    actionLabel = "Dismiss",
                    onAction = routes::clear,
                )
            }
        }

        // Right Floating Map Controls
        if (styleUrl.isNotBlank()) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                MapControlButton(
                    description = "Center on my location",
                    onClick = {
                        if (PERMISSIONS.any { context.granted(it) }) locate() else explain = true
                    },
                ) {
                    Icon(Icons.Rounded.LocationOn, contentDescription = null)
                }
                if (visibleShelters.isNotEmpty()) {
                    MapControlButton(
                        description = "Fit all shelters on screen",
                        onClick = ::fitShelters,
                    ) {
                        Icon(Icons.Rounded.Home, contentDescription = null)
                    }
                }
                MapControlButton(
                    description = "Reset map view",
                    onClick = { map?.animateCamera(CameraUpdateFactory.newCameraPosition(DEFAULT_CAMERA)) },
                ) {
                    Icon(Icons.Rounded.Place, contentDescription = null)
                }
                MapControlButton(
                    description = "Zoom in",
                    onClick = { map?.animateCamera(CameraUpdateFactory.zoomIn()) },
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                }
                MapControlButton(
                    description = "Zoom out",
                    onClick = { map?.animateCamera(CameraUpdateFactory.zoomOut()) },
                ) {
                    Text("−", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                if (offlinePackAllowed) {
                    MapControlButton(
                        description = "Offline map download",
                        onClick = { showPack = true },
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null)
                    }
                }
            }
        }

        // Bottom Primary Bar / Expandable Details Sheet
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            AnimatedVisibility(
                visible = hasSheetContent,
                enter = fadeIn(tween(animMs)) + slideInVertically(tween(animMs)) { it / 3 },
                exit = fadeOut(tween(animMs)) + slideOutVertically(tween(animMs)) { it / 3 },
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 310.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(Spacing.m),
                        verticalArrangement = Arrangement.spacedBy(Spacing.s),
                    ) {
                        if (selected.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (selected.size == 1) "Selected Shelter" else "${selected.size} Shelters Here",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                IconButton(
                                    onClick = { viewModel.select(emptyList()) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close shelter details")
                                }
                            }
                            selected.forEach { shelter ->
                                ResQSurfaceCard(tone = if (shelter.isOpen) StatusTone.SAFE else StatusTone.NEUTRAL) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(shelter.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                shelter.address,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        StatusBadge(
                                            label = if (shelter.isOpen) "Open" else "Closed",
                                            tone = if (shelter.isOpen) StatusTone.SAFE else StatusTone.NEUTRAL,
                                            icon = null,
                                        )
                                    }
                                    val beds = shelter.resources.beds?.let { "${it.available}/${it.total} beds" } ?: "Beds unreported"
                                    Text(
                                        listOfNotNull(
                                            beds,
                                            if (shelter.isDemo) "Sample listing" else null,
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    val canRoute = shelter.isOpen && shelter.hasValidLocation
                                    Button(
                                        onClick = { askRouteFor = RouteTarget.ToShelter(shelter) },
                                        enabled = canRoute && !routeState.loading,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Text("  Get nearest & safest path")
                                    }
                                    if (!shelter.hasValidLocation) {
                                        Text(
                                            "Route unavailable: missing coordinates.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    } else if (!shelter.isOpen) {
                                        Text(
                                            "Route unavailable: shelter is closed.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else if (tapped.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Hazard Details", style = MaterialTheme.typography.titleMedium)
                                IconButton(
                                    onClick = { tappedHazards = emptyList() },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close hazard details")
                                }
                            }
                            tapped.forEach { hazard ->
                                val tone = if (hazard.status == "VERIFIED") StatusTone.DANGER else StatusTone.WARNING
                                ResQSurfaceCard(tone = tone) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(categoryLabel(hazard.category), style = MaterialTheme.typography.titleSmall)
                                        StatusBadge(statusLabel(hazard.status), tone)
                                    }
                                    Text("${severityLabel(hazard.severity)} severity", style = MaterialTheme.typography.labelMedium)
                                    Text(hazard.description, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        } else if (route != null) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Recommended Route", style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = routes::clear) { Text("Clear route") }
                            }
                            routeState.savedAt?.let { saved ->
                                val old = isStale(saved, System.currentTimeMillis(), ROUTE_STALE_MS)
                                StateBanner(
                                    tone = StatusTone.WARNING,
                                    title = if (old) "Saved route (outdated)" else "Saved route",
                                    message = "Downloaded ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(saved))}. " +
                                        "Starts from your earlier position and is not checked against newer hazards.",
                                )
                            }
                            routeState.notice?.let { notice ->
                                StateBanner(tone = StatusTone.INFO, title = "Route update", message = notice)
                            }
                            RouteSummary(route)
                        }
                    }
                }
            }

            if (selected.isEmpty() && tapped.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(Spacing.s),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { askRouteFor = RouteTarget.Nearest },
                            enabled = !routeState.loading,
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Nearest shelter route")
                        }
                        OutlinedButton(
                            onClick = onReportHazard,
                            modifier = Modifier.heightIn(min = 50.dp),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Hazard")
                        }
                    }
                }
            }
        }
    }

    if (showPack) OfflinePackDialog(map?.projection?.visibleRegion?.latLngBounds) { showPack = false }

    askRouteFor?.let { target ->
        val valid = headcount.isBlank() || parseHeadcount(headcount) != null
        val dialogTitle = when (target) {
            RouteTarget.Nearest -> "Find shelter route"
            is RouteTarget.ToShelter -> "Route to ${target.shelter.name}"
        }
        AlertDialog(
            onDismissRequest = { askRouteFor = null },
            title = { Text(dialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedTextField(
                        value = headcount,
                        onValueChange = { headcount = it },
                        label = { Text("People needing beds (optional)") },
                        isError = !valid,
                        supportingText = { if (!valid) Text("Enter a whole number from 1 to 1000.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Your location is used to compute a route around verified hazards. No route can be guaranteed safe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    val parsed = parseHeadcount(headcount)
                    val shelterId = (target as? RouteTarget.ToShelter)?.shelter?.id
                    askRouteFor = null
                    viewModel.select(emptyList())
                    if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                        routes.find(parsed, shelterId)
                    } else {
                        pendingRouteTarget = target
                        routePermission.launch(PERMISSIONS)
                    }
                }) { Text("Find route") }
            },
            dismissButton = { TextButton(onClick = { askRouteFor = null }) { Text("Cancel") } },
        )
    }

    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Show your location?") },
        text = { Text("ResQ uses your location while the map is open to center near you and calculate routes when requested.") },
        confirmButton = { TextButton(onClick = { explain = false; permission.launch(PERMISSIONS) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } },
    )
}

@Composable
private fun MapControlButton(
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = description },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            content = content,
        )
    }
}
