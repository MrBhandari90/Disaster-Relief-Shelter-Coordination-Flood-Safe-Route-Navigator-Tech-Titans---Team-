package com.resq.emergency.presentation.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Looper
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
import com.resq.emergency.data.WsStreamState
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.lastKnownLocation
import com.resq.emergency.data.offline.HAZARD_STALE_MS
import com.resq.emergency.data.offline.ROUTE_STALE_MS
import com.resq.emergency.data.offline.SHELTER_STALE_MS
import com.resq.emergency.data.offline.isStale
import com.resq.emergency.presentation.hazards.HazardViewModel
import com.resq.emergency.presentation.hazards.categoryLabel
import com.resq.emergency.presentation.hazards.severityLabel
import com.resq.emergency.presentation.hazards.statusLabel
import java.text.DateFormat
import java.util.Date
import java.util.Locale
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

private const val OPENFREEMAP_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
private const val OPENFREEMAP_DARK = "https://tiles.openfreemap.org/styles/dark"

private sealed interface RouteTarget {
    data object Nearest : RouteTarget
    data class ToShelter(val shelter: Shelter) : RouteTarget
}

private fun formatDistance(km: Double): String =
    if (km < 1.0) String.format(Locale.US, "%d m away", (km * 1000).toInt())
    else String.format(Locale.US, "%.1f km away", km)

private fun formatShortTime(epochMs: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochMs))

private fun formatIsoBrief(raw: String?): String {
    if (raw.isNullOrBlank()) return "Unknown"
    return raw.substringBefore('.').replace('T', ' ').take(16)
}

private fun formatCacheAge(savedAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val diffMin = ((nowMs - savedAtMs).coerceAtLeast(0L) / 60_000L).toInt()
    return when {
        diffMin < 1 -> "Saved <1 min ago"
        diffMin < 60 -> "Saved $diffMin min ago"
        else -> "Saved ${diffMin / 60}h ago"
    }
}

private fun severityTone(severity: String): StatusTone = when (severity.uppercase()) {
    "CRITICAL", "HIGH" -> StatusTone.DANGER
    "MODERATE" -> StatusTone.WARNING
    "LOW" -> StatusTone.INFO
    else -> StatusTone.NEUTRAL
}

@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("MissingPermission")
@Composable
fun MapScreen(
    userId: String,
    onOpenShelters: () -> Unit,
    hazards: HazardViewModel,
    onReportHazard: () -> Unit,
    onPinFinished: () -> Unit,
    onOpenNearbyEmergency: (String) -> Unit = {},
    isAdmin: Boolean = false,
    viewModel: MapViewModel = viewModel(),
    routes: RouteViewModel = viewModel(),
) {
    val context = LocalContext.current
    val app = context.applicationContext as ResQApplication
    val density = LocalDensity.current.density
    val state by viewModel.state.collectAsStateWithLifecycle()
    val layersState by viewModel.layers.collectAsStateWithLifecycle()
    val searchState by viewModel.search.collectAsStateWithLifecycle()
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
    var tappedSafeZones by remember { mutableStateOf<List<String>>(emptyList()) }
    var tappedBlockedRoads by remember { mutableStateOf<List<String>>(emptyList()) }
    var tappedSosIds by remember { mutableStateOf<List<String>>(emptyList()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var askRouteFor by remember { mutableStateOf<RouteTarget?>(null) }
    var pendingRouteTarget by remember { mutableStateOf<RouteTarget?>(null) }
    var showPack by remember { mutableStateOf(false) }
    var showLegend by rememberSaveable { mutableStateOf(false) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var openSheltersOnly by rememberSaveable { mutableStateOf(false) }
    var headcount by remember { mutableStateOf("") }

    val systemDark = isSystemInDarkTheme()
    val wantDark = layersState.darkMapStyle ?: systemDark
    val baseStyleUrl = BuildConfig.MAP_STYLE_URL
    var fallbackToLight by remember { mutableStateOf(false) }
    val activeStyleUrl = if (!fallbackToLight && wantDark && baseStyleUrl == OPENFREEMAP_LIGHT) {
        OPENFREEMAP_DARK
    } else {
        baseStyleUrl
    }

    val reducedMotion = Motion.reducedMotion()
    val animMs = if (reducedMotion) 0 else Motion.NORMAL_MS

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var view by remember { mutableStateOf<MapView?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var tilesFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    // Foreground GPS state kept in memory on the map screen.
    var me by remember { mutableStateOf<LatLng?>(null) }
    var meAccuracyM by remember { mutableStateOf<Float?>(null) }
    var meUpdatedAtMs by remember { mutableStateOf<Long?>(null) }
    var meIsLastKnown by remember { mutableStateOf(false) }
    var autoCenteredOnce by rememberSaveable { mutableStateOf(viewModel.camera != null) }

    var locationMessage by remember { mutableStateOf<String?>(null) }
    var denied by remember { mutableStateOf(false) }
    var explain by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf<Job?>(null) }

    val visibleShelters = remember(state.shelters, openSheltersOnly) {
        if (openSheltersOnly) state.shelters.filter { it.isOpen } else state.shelters
    }

    val authorizedSosPoints = remember(activeAcceptedDetail, layersState.adminSosItems, isAdmin) {
        buildList {
            activeAcceptedDetail?.let { detail ->
                val lat = detail.latitude
                val lon = detail.longitude
                if (lat != null && lon != null) add(Triple(detail.sosId, lat, lon))
            }
            if (isAdmin) {
                layersState.adminSosItems.forEach { item ->
                    val lat = item.latitude
                    val lon = item.longitude
                    if (lat != null && lon != null && none { it.first == item.id }) {
                        add(Triple(item.id, lat, lon))
                    }
                }
            }
        }
    }

    fun applyFix(fix: Location, isLast: Boolean, moveCamera: Boolean) {
        val point = LatLng(fix.latitude, fix.longitude)
        me = point
        meAccuracyM = if (fix.hasAccuracy()) fix.accuracy else null
        meUpdatedAtMs = if (fix.time > 0L) fix.time else System.currentTimeMillis()
        meIsLastKnown = isLast
        routes.updateCurrentLocation(fix.latitude, fix.longitude, meAccuracyM)
        val fine = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val accText = if (fix.hasAccuracy()) " (±${fix.accuracy.toInt()} m)" else ""
        val timeText = formatShortTime(meUpdatedAtMs!!)
        locationMessage = if (isLast) {
            "Last known location$accText · $timeText"
        } else {
            (if (fine) "GPS live" else "Network location") + "$accText · $timeText"
        }
        if (moveCamera) {
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(point, if (fine) 14.2 else 11.5))
        }
    }

    fun locate() {
        locating?.cancel()
        locating = scope.launch {
            denied = false
            locationMessage = "Finding your current location…"
            val fine = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
            val fresh = currentLocation(context, fine, timeoutMs = 15_000L)
            if (fresh != null) {
                applyFix(fresh, isLast = false, moveCamera = true)
            } else {
                val cached = lastKnownLocation(context, fine)
                if (cached != null) {
                    applyFix(cached, isLast = true, moveCamera = true)
                } else {
                    me = null
                    meAccuracyM = null
                    locationMessage = "Location unavailable. Enable GPS or device location."
                }
            }
        }
    }

    // Battery-efficient foreground GPS updates while map screen is visible.
    DisposableEffect(lifecycleOwner, context) {
        val manager = context.getSystemService(LocationManager::class.java)
        var activeListeners: List<LocationListenerCompat> = emptyList()

        fun stopUpdates() {
            if (manager != null) {
                activeListeners.forEach { l -> runCatching { manager.removeUpdates(l) } }
            }
            activeListeners = emptyList()
        }

        fun startUpdates() {
            if (manager == null || activeListeners.isNotEmpty()) return
            if (!PERMISSIONS.any { context.granted(it) }) return
            val fine = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
            if (me == null) {
                lastKnownLocation(context, fine)?.let { last ->
                    applyFix(last, isLast = true, moveCamera = !autoCenteredOnce)
                    autoCenteredOnce = true
                }
            }
            val providers = listOfNotNull(
                if (fine) LocationManager.GPS_PROVIDER else null,
                if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
                LocationManager.NETWORK_PROVIDER,
            ).distinct().filter { it in manager.allProviders && manager.isProviderEnabled(it) }

            val created = mutableListOf<LocationListenerCompat>()
            providers.forEach { provider ->
                val listener = LocationListenerCompat { loc ->
                    val shouldCenter = !autoCenteredOnce
                    autoCenteredOnce = true
                    applyFix(loc, isLast = false, moveCamera = shouldCenter)
                }
                created += listener
                runCatching {
                    manager.requestLocationUpdates(
                        provider,
                        5_000L,
                        10f,
                        listener,
                        Looper.getMainLooper(),
                    )
                }
            }
            activeListeners = created
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> startUpdates()
                Lifecycle.Event.ON_STOP -> stopUpdates()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            startUpdates()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopUpdates()
        }
    }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) locate() else {
            denied = true
            locationMessage = "Location permission denied. Cached map & shelters still work."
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
            val s = (target as? RouteTarget.ToShelter)?.shelter
            routes.find(parseHeadcount(headcount), s?.id, s?.name)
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
    LaunchedEffect(style, route, routeState.previousUnsuitableRoute) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        ready.showPreviousRoute(routeState.previousUnsuitableRoute)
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

    suspend fun refreshAllLayers() {
        val b = map?.projection?.visibleRegion?.latLngBounds
        viewModel.refresh()
        if (b != null) {
            viewModel.refreshDisasterLayers(b.latitudeSouth, b.latitudeNorth, b.longitudeWest, b.longitudeEast, isAdmin = isAdmin)
        } else {
            viewModel.refreshDisasterLayers(isAdmin = isAdmin)
        }
        viewModel.refreshAdminSosIfAuthorized(isAdmin) { app.fetchAdminSos(limit = 50) }
    }

    LaunchedEffect(Unit) { refreshAllLayers() }

    LaunchedEffect(map) {
        val current = map ?: return@LaunchedEffect
        val load = {
            val b = current.projection.visibleRegion.latLngBounds
            hazards.load(b.latitudeSouth, b.latitudeNorth, b.longitudeWest, b.longitudeEast)
            viewModel.refreshDisasterLayers(
                b.latitudeSouth,
                b.latitudeNorth,
                b.longitudeWest,
                b.longitudeEast,
                isAdmin = isAdmin,
            )
        }
        current.addOnCameraIdleListener(load)
        load()
    }
    val wsState by app.hazardStream.connectionState.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val wsObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> app.hazardStream.start()
                Lifecycle.Event.ON_STOP -> app.hazardStream.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(wsObserver)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            app.hazardStream.start()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(wsObserver)
            app.hazardStream.stop()
        }
    }

    LaunchedEffect(Unit) {
        app.hazardStream.events.collect { event ->
            hazards.onRealtimeEvent(event)
            routes.onHazardEvent(event)
        }
    }

    LaunchedEffect(lifecycleOwner, wsState) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val intervalMs = if (wsState == WsStreamState.CONNECTED) 30_000L else 8_000L
            while (true) {
                delay(intervalMs)
                hazards.poll()
                refreshAllLayers()
            }
        }
    }
    LaunchedEffect(hazardState.items, hazardState.revision, hazardState.loadedAt, hazardState.fromCache) {
        routes.evaluateRestHazards(
            hazards = hazardState.items,
            revision = hazardState.revision,
            syncedAtMs = hazardState.loadedAt,
            fromCache = hazardState.fromCache,
        )
    }
    LaunchedEffect(state.fetchedAt, state.fromCache) {
        if (!state.fromCache && state.fetchedAt != null) routes.checkDestination(state.shelters)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (locating?.isActive == true) locationMessage = null
        locating?.cancel()
        if (routeState.loading) routes.clear()
    }

    DisposableEffect(view, activeStyleUrl) {
        val current = view
        val listener = MapView.OnDidFailLoadingMapListener {
            if (activeStyleUrl != baseStyleUrl) {
                fallbackToLight = true
                attempt++
            } else {
                tilesFailed = true
            }
        }
        current?.addOnDidFailLoadingMapListener(listener)
        onDispose { current?.removeOnDidFailLoadingMapListener(listener) }
    }
    LaunchedEffect(map, activeStyleUrl, attempt) {
        if (activeStyleUrl.isBlank()) return@LaunchedEffect
        tilesFailed = false
        style = null
        map?.setStyle(Style.Builder().fromUri(activeStyleUrl)) {
            it.addResQLayers(density)
            it.applyLayerFilters(layersState.filters)
            tilesFailed = false
            style = it
        }
    }
    LaunchedEffect(style, visibleShelters) { style?.takeIf { it.isFullyLoaded }?.showShelters(visibleShelters) }
    LaunchedEffect(style, state.shelters, state.selectedIds) {
        val highlighted = state.shelters.filter { it.id in state.selectedIds }
        style?.takeIf { it.isFullyLoaded }?.showSelectedShelters(highlighted)
    }
    LaunchedEffect(style, layersState.safeZones) {
        style?.takeIf { it.isFullyLoaded }?.showSafeZones(layersState.safeZones)
    }
    LaunchedEffect(style, layersState.blockedRoads) {
        style?.takeIf { it.isFullyLoaded }?.showBlockedRoads(layersState.blockedRoads)
    }
    LaunchedEffect(style, hazardState.items, layersState.filters.verifiedOnly) {
        style?.takeIf { it.isFullyLoaded }?.showHazards(hazardState.items, density, layersState.filters.verifiedOnly)
    }
    LaunchedEffect(style, layersState.filters) {
        style?.takeIf { it.isFullyLoaded }?.applyLayerFilters(layersState.filters)
    }
    LaunchedEffect(style, form.pinDraft, form.place, form.pinMode) {
        val point = if (form.pinMode) form.pinDraft else form.place?.takeIf { !it.fromGps }
        style?.takeIf { it.isFullyLoaded }?.showPin(point?.latitude, point?.longitude)
    }
    LaunchedEffect(style, me, meAccuracyM) {
        style?.takeIf { it.isFullyLoaded }?.showUser(me?.latitude, me?.longitude, meAccuracyM)
    }
    LaunchedEffect(style, authorizedSosPoints) {
        style?.takeIf { it.isFullyLoaded }?.showSosMarkers(authorizedSosPoints)
    }

    val sheltersStale = state.fetchedAt?.let { isStale(it, System.currentTimeMillis(), SHELTER_STALE_MS) } == true
    val hazardsStale = hazardState.loadedAt?.let { isStale(it, System.currentTimeMillis(), HAZARD_STALE_MS) } == true
    val anyFromCache = state.fromCache || hazardState.fromCache ||
        layersState.safeZonesFromCache || layersState.blockedRoadsFromCache
    val latestSyncMs = listOfNotNull(
        layersState.lastPollAtMs,
        state.fetchedAt,
        hazardState.loadedAt,
        layersState.safeZonesSyncedAt,
        layersState.blockedRoadsSyncedAt,
    ).maxOrNull()

    val selected = state.shelters.filter { it.id in state.selectedIds }
    val tappedZones = layersState.safeZones.filter { it.id in tappedSafeZones }
    val tappedRoads = layersState.blockedRoads.filter { it.hazardId in tappedBlockedRoads }
    val tapped = hazardState.items.filter { it.id in tappedHazards }
    val tappedAdminSos = if (isAdmin) layersState.adminSosItems.filter { it.id in tappedSosIds } else emptyList()
    val tappedCommunitySos = activeAcceptedDetail?.takeIf { it.sosId in tappedSosIds }

    val hasSheetContent = selected.isNotEmpty() || tappedZones.isNotEmpty() ||
        tappedRoads.isNotEmpty() || tapped.isNotEmpty() ||
        tappedAdminSos.isNotEmpty() || tappedCommunitySos != null ||
        route != null || routeState.alternativeSuggestion != null

    Box(Modifier.fillMaxSize()) {
        if (activeStyleUrl.isBlank()) {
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
                onSafeZonesTapped = { tappedSafeZones = it },
                onBlockedRoadsTapped = { tappedBlockedRoads = it },
                onSosTapped = { tappedSosIds = it },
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
                            "Cached shelters and saved disaster records remain accessible offline.",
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

        // Top Floating Control Bar, Search, Filters & Legend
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
                        Box(Modifier.weight(1f)) {
                            when {
                                state.loading || hazardState.loading ->
                                    StatusBadge("Updating…", StatusTone.INFO, icon = null)
                                anyFromCache || sheltersStale || hazardsStale -> {
                                    val ageLabel = latestSyncMs?.let { formatCacheAge(it) } ?: "Offline cache"
                                    StatusBadge("Offline · $ageLabel", StatusTone.WARNING, icon = null)
                                }
                                state.error != null || hazardState.error != null ->
                                    StatusBadge("Offline", StatusTone.NEUTRAL, icon = null)
                                else -> {
                                    val timeStr = latestSyncMs?.let { " · ${formatShortTime(it)}" } ?: ""
                                    StatusBadge("Live$timeStr", StatusTone.SAFE, icon = null)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    showSearch = !showSearch
                                    if (showSearch) showFilters = false
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = "Search location or shelter")
                            }
                            IconButton(
                                onClick = {
                                    showFilters = !showFilters
                                    if (showFilters) showSearch = false
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = "Toggle disaster map filters")
                            }
                            IconButton(
                                onClick = { showLegend = !showLegend },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.Info, contentDescription = "Toggle map legend")
                            }
                            IconButton(
                                onClick = {
                                    hazards.reload()
                                    scope.launch { refreshAllLayers() }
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

                    // Expandable Search Panel (Local Shelters/Safe Zones + OSM Nominatim)
                    AnimatedVisibility(visible = showSearch) {
                        Column(
                            Modifier.padding(top = Spacing.xs, bottom = Spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            OutlinedTextField(
                                value = searchState.query,
                                onValueChange = viewModel::setSearchQuery,
                                placeholder = { Text("Search shelters, safe zones, or places") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { viewModel.runSearch() }),
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (searchState.query.isNotEmpty()) {
                                            IconButton(onClick = viewModel::clearSearch) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                            }
                                        }
                                        IconButton(onClick = viewModel::runSearch) {
                                            Icon(Icons.Rounded.Search, contentDescription = "Run search")
                                        }
                                    }
                                },
                            )
                            if (searchState.searching) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            if (searchState.results.isNotEmpty()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    searchState.results.forEach { hit ->
                                        Surface(
                                            shape = MaterialTheme.shapes.small,
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    map?.animateCamera(
                                                        CameraUpdateFactory.newLatLngZoom(
                                                            LatLng(hit.latitude, hit.longitude),
                                                            15.0,
                                                        ),
                                                    )
                                                    hit.shelterId?.let { id -> viewModel.select(listOf(id)) }
                                                    hit.safeZoneId?.let { id -> tappedSafeZones = listOf(id) }
                                                    showSearch = false
                                                },
                                        ) {
                                            Column(Modifier.padding(horizontal = Spacing.s, vertical = 6.dp)) {
                                                Text(
                                                    hit.title,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    hit.subtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (searchState.query.trim().length >= 2 && !searchState.searching) {
                                Text(
                                    "Press search to look up places on OpenStreetMap.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // Expandable Layer Filters + Map Theme
                    AnimatedVisibility(visible = showFilters) {
                        Column(
                            Modifier.padding(top = Spacing.xs, bottom = Spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FilterChip(
                                    selected = layersState.filters.showShelters,
                                    onClick = { viewModel.setFilters { it.copy(showShelters = !it.showShelters) } },
                                    label = { Text("Shelters") },
                                )
                                FilterChip(
                                    selected = openSheltersOnly,
                                    onClick = { openSheltersOnly = !openSheltersOnly },
                                    label = { Text("Open only") },
                                )
                                FilterChip(
                                    selected = layersState.filters.showSafeZones,
                                    onClick = { viewModel.setFilters { it.copy(showSafeZones = !it.showSafeZones) } },
                                    label = { Text("Safe zones") },
                                )
                                FilterChip(
                                    selected = layersState.filters.showHazards,
                                    onClick = { viewModel.setFilters { it.copy(showHazards = !it.showHazards) } },
                                    label = { Text("Hazards") },
                                )
                                FilterChip(
                                    selected = layersState.filters.showBlockedRoads,
                                    onClick = { viewModel.setFilters { it.copy(showBlockedRoads = !it.showBlockedRoads) } },
                                    label = { Text("Blocked roads") },
                                )
                                FilterChip(
                                    selected = layersState.filters.verifiedOnly,
                                    onClick = { viewModel.setFilters { it.copy(verifiedOnly = !it.verifiedOnly) } },
                                    label = { Text("Verified hazards") },
                                )
                                if (isAdmin || activeAcceptedDetail != null) {
                                    FilterChip(
                                        selected = layersState.filters.showSos,
                                        onClick = { viewModel.setFilters { it.copy(showSos = !it.showSos) } },
                                        label = { Text("SOS alerts") },
                                    )
                                }
                                FilterChip(
                                    selected = wantDark,
                                    onClick = {
                                        fallbackToLight = false
                                        viewModel.toggleMapTheme(wantDark)
                                    },
                                    label = { Text(if (wantDark) "Dark map" else "Light map") },
                                )
                            }
                        }
                    }

                    // Expandable Semantic Legend
                    AnimatedVisibility(visible = showLegend) {
                        Column(
                            Modifier.padding(top = Spacing.xs, bottom = Spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                listOf(
                                    Marker.USER to "You (GPS)",
                                    Marker.SHELTER_AVAILABLE to "Available shelter",
                                    Marker.SHELTER_LIMITED to "Limited shelter",
                                    Marker.SHELTER_FULL to "Full shelter",
                                    Marker.SHELTER_CLOSED to "Closed shelter",
                                    Marker.SAFE_ZONE to "Verified safe zone",
                                    Marker.SOS to "Authorized SOS",
                                ).forEach { (marker, label) ->
                                    val icon = remember(marker, density) { markerBitmap(marker, density).asImageBitmap() }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Image(icon, null, Modifier.size(18.dp))
                                        Text(label, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                listOf(
                                    Triple("VERIFIED", "LOW", "Low hazard"),
                                    Triple("VERIFIED", "MODERATE", "Moderate hazard"),
                                    Triple("VERIFIED", "HIGH", "High hazard"),
                                    Triple("VERIFIED", "CRITICAL", "Critical hazard"),
                                    Triple("PENDING", "MODERATE", "Unconfirmed report"),
                                ).forEach { (st, sev, label) ->
                                    val icon = remember(st, sev, density) {
                                        hazardMarkerBitmap(st, sev, "FLOOD", density).asImageBitmap()
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Image(icon, null, Modifier.size(18.dp))
                                        Text(label, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.width(18.dp).height(4.dp).background(Color(0xFF42A5F5)))
                                    Text("Recommended route", style = MaterialTheme.typography.labelMedium)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.width(18.dp).height(4.dp).background(Color(0xFF757575)))
                                    Text("Previous route", style = MaterialTheme.typography.labelMedium)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.width(18.dp).height(4.dp).background(Color(0xFFC62828)))
                                    Text("Blocked road", style = MaterialTheme.typography.labelMedium)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.width(18.dp).height(4.dp).background(Color(0xFFF57C00)))
                                    Text("Hazardous road", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Text(
                                "Unconfirmed citizen reports are shown with dashed borders and do not block routes.",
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

            if (routeState.loading || routeState.recalculating) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (routeState.recalculating) {
                                routeState.notice ?: "Confirmed hazard detected ahead. Recalculating route..."
                            } else {
                                "Calculating shortest safe route…"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            } else if (route == null && routeState.notice != null) {
                StateBanner(
                    tone = StatusTone.INFO,
                    title = "Navigation update",
                    message = routeState.notice!!,
                    actionLabel = "Dismiss",
                    onAction = routes::dismissNotice,
                )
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
        if (activeStyleUrl.isNotBlank()) {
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
                            .heightIn(max = 330.dp)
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
                                val markerKind = shelterMarker(shelter)
                                val statusLabel = when (markerKind) {
                                    Marker.SHELTER_AVAILABLE -> "Available"
                                    Marker.SHELTER_LIMITED -> "Limited"
                                    Marker.SHELTER_FULL -> "Full"
                                    else -> "Closed"
                                }
                                val statusTone = when (markerKind) {
                                    Marker.SHELTER_AVAILABLE -> StatusTone.SAFE
                                    Marker.SHELTER_LIMITED -> StatusTone.WARNING
                                    Marker.SHELTER_FULL -> StatusTone.DANGER
                                    else -> StatusTone.NEUTRAL
                                }
                                val distLabel = if (me != null && shelter.hasValidLocation) {
                                    formatDistance(haversineKm(me!!.latitude, me!!.longitude, shelter.latitude!!, shelter.longitude!!))
                                } else null

                                ResQSurfaceCard(tone = statusTone) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(shelter.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                listOfNotNull(shelter.address, distLabel).joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        StatusBadge(label = statusLabel, tone = statusTone, icon = null)
                                    }
                                    val beds = shelter.resources.beds?.let { "${it.available}/${it.total} beds" } ?: "Beds unreported"
                                    val food = shelter.resources.food?.let { "Food ${it.available}/${it.total}" }
                                    val med = shelter.resources.medical?.let { "Medical ${it.available}/${it.total}" }
                                    Text(
                                        listOfNotNull(
                                            beds,
                                            food,
                                            med,
                                            if (shelter.isDemo) "Demo listing" else null,
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        "Updated: ${formatIsoBrief(shelter.updatedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        } else if (tappedZones.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Designated Safe Zone", style = MaterialTheme.typography.titleMedium)
                                IconButton(
                                    onClick = { tappedSafeZones = emptyList() },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close safe zone details")
                                }
                            }
                            tappedZones.forEach { zone ->
                                val distLabel = me?.let {
                                    formatDistance(haversineKm(it.latitude, it.longitude, zone.latitude, zone.longitude))
                                }
                                ResQSurfaceCard(tone = StatusTone.SAFE) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(zone.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        StatusBadge("Verified safe zone", StatusTone.SAFE)
                                    }
                                    if (zone.description.isNotBlank()) {
                                        Text(zone.description, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(
                                        listOfNotNull(
                                            "${zone.radiusM.toInt()} m radius",
                                            zone.accessibility.ifBlank { null },
                                            distLabel,
                                            if (zone.isDemo) "Demo zone" else null,
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        "Verified: ${formatIsoBrief(zone.verifiedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else if (tappedRoads.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Blocked / Hazardous Road", style = MaterialTheme.typography.titleMedium)
                                IconButton(
                                    onClick = { tappedBlockedRoads = emptyList() },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close road blockage details")
                                }
                            }
                            tappedRoads.forEach { road ->
                                val tone = if (road.isBlocked) StatusTone.DANGER else StatusTone.WARNING
                                ResQSurfaceCard(tone = tone) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(categoryLabel(road.category), style = MaterialTheme.typography.titleSmall)
                                        StatusBadge(
                                            if (road.isBlocked) "Road blocked" else "Hazardous road",
                                            tone,
                                        )
                                    }
                                    Text(
                                        "${severityLabel(road.severity)} severity · ${road.verificationStatus}",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    Text(road.reason, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "OSM segment #${road.segmentId} · Updated ${formatIsoBrief(road.updatedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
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
                                val statusTone = if (hazard.status == "VERIFIED") StatusTone.DANGER else StatusTone.WARNING
                                ResQSurfaceCard(tone = severityTone(hazard.severity)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(categoryLabel(hazard.category), style = MaterialTheme.typography.titleSmall)
                                        StatusBadge(statusLabel(hazard.status), statusTone)
                                    }
                                    Text("${severityLabel(hazard.severity)} severity", style = MaterialTheme.typography.labelMedium)
                                    Text(hazard.description, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "Reported: ${formatIsoBrief(hazard.createdAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else if (tappedCommunitySos != null || tappedAdminSos.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Authorized Emergency SOS", style = MaterialTheme.typography.titleMedium)
                                IconButton(
                                    onClick = { tappedSosIds = emptyList() },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close SOS details")
                                }
                            }
                            tappedCommunitySos?.let { detail ->
                                ResQSurfaceCard(tone = StatusTone.DANGER) {
                                    Text("Community SOS · ${detail.category}", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${detail.headcount} person(s) · Status: ${detail.lifecycleStatus}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Button(
                                        onClick = { onOpenNearbyEmergency(detail.sosId) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Text("Open emergency response details")
                                    }
                                }
                            }
                            tappedAdminSos.forEach { item ->
                                ResQSurfaceCard(tone = StatusTone.DANGER) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "${item.category} (${item.headcount} ppl)",
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        StatusBadge(item.status, StatusTone.DANGER)
                                    }
                                    Text(
                                        "Sender: ${item.senderName ?: "Citizen"}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    item.notes?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(
                                        (if (item.locationIsLastKnown) "Last known location" else "Fresh GPS") +
                                            " · Created ${formatIsoBrief(item.createdAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else if (routeState.alternativeSuggestion != null) {
                            val alt = routeState.alternativeSuggestion!!
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Alternative Shelter Available", style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = routes::clear) { Text("Dismiss") }
                            }
                            StateBanner(
                                tone = StatusTone.WARNING,
                                title = "Selected shelter unreachable",
                                message = routeState.notice ?: "No available route to the selected shelter.",
                            )
                            RouteSummary(
                                route = alt,
                                lastHazardSyncAtMs = routeState.lastHazardSyncAtMs,
                                hazardOutdated = routeState.hazardOutdated,
                            )
                            Button(
                                onClick = routes::acceptAlternativeSuggestion,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text("Switch navigation to ${alt.shelterName}")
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
                                    title = if (old) "Saved offline route (outdated)" else "Saved offline route",
                                    message = "${formatCacheAge(saved)}. Live hazard updates are unavailable.",
                                )
                            }
                            routeState.notice?.let { notice ->
                                StateBanner(
                                    tone = if (notice.contains("Alternative route", true) || notice.contains("Switched", true)) {
                                        StatusTone.SAFE
                                    } else {
                                        StatusTone.INFO
                                    },
                                    title = "Dynamic route update",
                                    message = notice,
                                )
                            }
                            RouteSummary(
                                route = route,
                                lastHazardSyncAtMs = routeState.lastHazardSyncAtMs,
                                hazardOutdated = routeState.hazardOutdated,
                            )
                        }
                    }
                }
            }

            if (selected.isEmpty() && tapped.isEmpty() && tappedZones.isEmpty() &&
                tappedRoads.isEmpty() && tappedAdminSos.isEmpty() && tappedCommunitySos == null
            ) {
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
                        "Your location is used to compute a route avoiding verified hazards and blocked roads. No route can be guaranteed safe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    val parsed = parseHeadcount(headcount)
                    val targetShelter = (target as? RouteTarget.ToShelter)?.shelter
                    askRouteFor = null
                    viewModel.select(emptyList())
                    if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                        routes.find(parsed, targetShelter?.id, targetShelter?.name)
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
