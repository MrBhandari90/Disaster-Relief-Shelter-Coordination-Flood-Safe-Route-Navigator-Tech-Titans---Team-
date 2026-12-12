package com.resq.emergency.presentation.map

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.BuildConfig
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.InfoCard
import com.resq.emergency.data.Shelter
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.offline.HAZARD_STALE_MS
import com.resq.emergency.data.offline.ROUTE_STALE_MS
import com.resq.emergency.data.offline.SHELTER_STALE_MS
import com.resq.emergency.data.offline.isStale
import com.resq.emergency.presentation.hazards.HazardViewModel
import com.resq.emergency.presentation.hazards.categoryLabel
import com.resq.emergency.presentation.hazards.details
import com.resq.emergency.presentation.shelters.details
import com.resq.emergency.presentation.shelters.title
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Job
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

@Composable
fun MapScreen(
    userId: String,
    onOpenShelters: () -> Unit,
    hazards: HazardViewModel,
    onReportHazard: () -> Unit,
    onPinFinished: () -> Unit,
    viewModel: MapViewModel = viewModel(),
    routes: RouteViewModel = viewModel(),
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val state by viewModel.state.collectAsStateWithLifecycle()
    val routeState by routes.state.collectAsStateWithLifecycle()
    val route = routeState.route
    LaunchedEffect(userId) { routes.bind(userId) }
    val hazardState by hazards.map.collectAsStateWithLifecycle()
    val form by hazards.form.collectAsStateWithLifecycle()
    var tappedHazards by remember { mutableStateOf<List<String>>(emptyList()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var askRouteFor by remember { mutableStateOf<RouteTarget?>(null) }
    var pendingRouteTarget by remember { mutableStateOf<RouteTarget?>(null) }
    var showPack by remember { mutableStateOf(false) }
    var headcount by remember { mutableStateOf("") }
    val styleUrl = BuildConfig.MAP_STYLE_URL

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

    fun locate() {
        locating?.cancel()
        locating = scope.launch {
            denied = false
            locationMessage = "Finding your location…"
            val fine = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
            val fix = currentLocation(context, fine)
            if (fix == null) {
                me = null
                locationMessage = "Location unavailable. Check that location is turned on" +
                    (if (fine) "." else ", or allow precise location.")
            } else {
                val point = LatLng(fix.latitude, fix.longitude)
                me = point
                locationMessage = (if (fine) "Location" else "Approximate location") +
                    (if (fix.hasAccuracy()) " (within about ${fix.accuracy.toInt()} m)" else "") +
                    " at the time you asked."
                map?.animateCamera(CameraUpdateFactory.newLatLngZoom(point, if (fine) 14.0 else 11.0))
            }
        }
    }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) locate() else {
            denied = true
            locationMessage = "Location permission denied. The map still works without it."
        }
    }

    fun fitShelters() {
        val points = state.shelters.filter { it.hasValidLocation }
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
        // A saved route's start is not where the user is now.
        if (routeState.savedAt == null) {
            routeState.origin?.let { (latitude, longitude) -> me = LatLng(latitude, longitude) }
        }
    }
    LaunchedEffect(style, route) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        ready.showRoute(route)
        if (route == null || routes.fittedRoute == route.calculatedAt) return@LaunchedEffect
        // Let the summary panel take its space before fitting the map to what is left.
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

    // Hazards follow the visible map area.
    LaunchedEffect(map) {
        val current = map ?: return@LaunchedEffect
        val load = {
            val b = current.projection.visibleRegion.latLngBounds
            hazards.load(b.latitudeSouth, b.latitudeNorth, b.longitudeWest, b.longitudeEast)
        }
        current.addOnCameraIdleListener(load)
        load()
    }
    // Automatic refresh while the screen is visible. The Refresh button is the manual fallback.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(30_000)
                hazards.poll()
                viewModel.refresh()
            }
        }
    }
    // Verified hazards changed: re-check the active route against them (once per change).
    LaunchedEffect(hazardState.revision) {
        val revision = hazardState.revision ?: return@LaunchedEffect
        val used = routes.state.value.route?.safety?.hazardRevision
        if (used != null && used != revision) routes.recalculate()
    }
    // Fresh server data only: a destination that closed or filled up is routed again.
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
    LaunchedEffect(style, state.shelters) { style?.takeIf { it.isFullyLoaded }?.showShelters(state.shelters) }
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

    Column(Modifier.fillMaxSize().padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        val savedAt = state.fetchedAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
        val unmapped = state.shelters.count { !it.hasValidLocation }
        Text(
            listOfNotNull(
                if (state.loading) "Loading shelters…" else null,
                state.error,
                if (state.fromCache) "Saved shelter data from $savedAt. It may be outdated." else null,
                if (state.fetchedAt?.let { isStale(it, System.currentTimeMillis(), SHELTER_STALE_MS) } == true)
                    "Shelter data is stale." else null,
                if (!state.loading && state.error == null && state.shelters.isEmpty()) "No shelters found." else null,
                if (unmapped > 0) "$unmapped shelter(s) have no usable coordinates." else null,
            ).joinToString("\n").ifEmpty { "Shelters as of $savedAt" },
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            listOf(Marker.USER to "You", Marker.OPEN to "Open", Marker.CLOSED to "Closed").forEach { (marker, label) ->
                val icon = remember(marker, density) { markerBitmap(marker, density).asImageBitmap() }
                Image(icon, null, Modifier.size(20.dp))
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            listOf(Marker.HAZARD_VERIFIED to "Verified hazard", Marker.HAZARD_PENDING to "Unconfirmed report")
                .forEach { (marker, label) ->
                    val icon = remember(marker, density) { markerBitmap(marker, density).asImageBitmap() }
                    Image(icon, null, Modifier.size(20.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium)
                }
        }
        Text(
            listOfNotNull(
                if (hazardState.loading) "Loading hazards…" else null,
                hazardState.error,
                if (hazardState.truncated) "Too many hazards to show here. Zoom in to see all of them." else null,
                hazardState.loadedAt?.let { "Hazards as of ${DateFormat.getDateTimeInstance().format(Date(it))}. Unconfirmed reports are not used for routing." },
                if (hazardState.fromCache) "Showing saved hazards; newer ones may be missing." else null,
                if (hazardState.loadedAt?.let { isStale(it, System.currentTimeMillis(), HAZARD_STALE_MS) } == true)
                    "Hazard data is stale." else null,
            ).joinToString("\n"),
            style = MaterialTheme.typography.bodySmall,
            color = if (hazardState.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Row {
            TextButton(onClick = hazards::reload, enabled = !hazardState.loading) { Text("Refresh hazards") }
            TextButton(onClick = onReportHazard) { Text("Report hazard") }
            if (offlinePackAllowed && styleUrl.isNotBlank()) {
                TextButton(onClick = { showPack = true }) { Text("Offline map") }
            }
        }
        if (form.pinMode) {
            Text(
                if (form.pinDraft == null) "Tap the map to place the hazard pin." else "Pin placed. Tap again to move it.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row {
                TextButton(enabled = form.pinDraft != null, onClick = { hazards.confirmPin(); onPinFinished() }) {
                    Text("Use this pin")
                }
                TextButton(onClick = { hazards.cancelPin(); onPinFinished() }) { Text("Cancel") }
            }
        }
        Row {
            TextButton(onClick = viewModel::refresh, enabled = !state.loading) {
                Text(if (state.error != null) "Retry" else "Refresh")
            }
            TextButton(onClick = onOpenShelters) { Text("List view") }
            TextButton(onClick = ::fitShelters, enabled = state.shelters.isNotEmpty()) { Text("Show shelters") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Button(onClick = { askRouteFor = RouteTarget.Nearest }, enabled = !routeState.loading) {
                Text("Find nearest safe shelter")
            }
            if (route != null || routeState.loading || routeState.error != null) {
                TextButton(onClick = routes::clear) { Text("Clear route") }
            }
        }
        if (routeState.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Calculating route…", style = MaterialTheme.typography.bodySmall)
        }
        routeState.savedAt?.let {
            val old = isStale(it, System.currentTimeMillis(), ROUTE_STALE_MS)
            Text(
                "CACHED ROUTE saved ${DateFormat.getDateTimeInstance().format(Date(it))}" +
                    (if (old) " (stale)" else "") +
                    ". It starts where you were then and is not checked against newer hazards. Not guaranteed safe.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
            )
        }
        routeState.notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        routeState.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (styleUrl.isBlank()) {
                InfoCard("Map unavailable", "No map tile source is configured. Use List view for shelters.")
            } else {
                CrisisMap(
                    Modifier.fillMaxSize(), viewModel,
                    onHazardsTapped = { tappedHazards = it },
                    onMapTapped = { point -> hazards.movePin(point.latitude, point.longitude) },
                ) { readyView, readyMap ->
                    view = readyView
                    map = readyMap
                }
                Column(Modifier.align(Alignment.TopEnd).padding(Spacing.s), horizontalAlignment = Alignment.End) {
                    FilledTonalButton(onClick = {
                        if (PERMISSIONS.any { context.granted(it) }) locate() else explain = true
                    }) { Text("My location") }
                    FilledTonalButton(onClick = {
                        map?.animateCamera(CameraUpdateFactory.newCameraPosition(DEFAULT_CAMERA))
                    }) { Text("Reset view") }
                    FilledTonalButton(onClick = { map?.animateCamera(CameraUpdateFactory.zoomIn()) }) { Text("+") }
                    FilledTonalButton(onClick = { map?.animateCamera(CameraUpdateFactory.zoomOut()) }) { Text("−") }
                }
                if (tilesFailed) Surface(Modifier.align(Alignment.Center)) {
                    Column(Modifier.padding(Spacing.m)) {
                        Text("Map tiles unavailable. Check your connection.")
                        Button(onClick = { attempt++ }) { Text("Retry map") }
                    }
                } else if (style == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }

        locationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (denied) TextButton(onClick = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        }) { Text("Open app settings") }

        if (route != null && state.selectedIds.isEmpty()) {
            Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                RouteSummary(route)
            }
        }

        val tapped = hazardState.items.filter { it.id in tappedHazards }
        if (tapped.isNotEmpty()) {
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                TextButton(onClick = { tappedHazards = emptyList() }) { Text("Close hazard details") }
                tapped.forEach { InfoCard("Hazard: " + categoryLabel(it.category), it.details()) }
            }
        }

        // Overlapping markers are all listed. The capped height keeps the map usable.
        val selected = state.shelters.filter { it.id in state.selectedIds }
        if (selected.isNotEmpty()) {
            Column(
                Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (selected.size == 1) "Selected shelter" else "${selected.size} shelters here",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    TextButton(onClick = { viewModel.select(emptyList()) }) { Text("Close details") }
                }
                selected.forEach { shelter ->
                    InfoCard(shelter.title(), shelter.details()) {
                        val canRoute = shelter.isOpen && shelter.hasValidLocation
                        Button(
                            onClick = { askRouteFor = RouteTarget.ToShelter(shelter) },
                            enabled = canRoute && !routeState.loading,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Get nearest & safest path")
                        }
                        if (!shelter.hasValidLocation) {
                            Text(
                                "Route unavailable: this shelter has no usable coordinates.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (!shelter.isOpen) {
                            Text(
                                "Route unavailable: this shelter is marked closed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
            RouteTarget.Nearest -> "Find a shelter route"
            is RouteTarget.ToShelter -> "Safest path to ${target.shelter.name}"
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
                    )
                    Text("Your precise location will be sent to the ResQ server to calculate this route.")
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
        text = { Text("ResQ uses your location once, while the map is open, to mark where you are. Showing it does not send it to the ResQ server; it is sent only when you request a shelter route.") },
        confirmButton = { TextButton(onClick = { explain = false; permission.launch(PERMISSIONS) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } },
    )
}
