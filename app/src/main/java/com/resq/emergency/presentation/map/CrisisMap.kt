package com.resq.emergency.presentation.map

import android.graphics.RectF
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView

val DEFAULT_CAMERA: CameraPosition =
    CameraPosition.Builder().target(LatLng(20.59, 78.96)).zoom(4.2).build()

/** Hosts one MapView for as long as the screen is composed and forwards its lifecycle. */
@Composable
fun CrisisMap(
    modifier: Modifier,
    viewModel: MapViewModel,
    onHazardsTapped: (List<String>) -> Unit = {},
    onSafeZonesTapped: (List<String>) -> Unit = {},
    onBlockedRoadsTapped: (List<String>) -> Unit = {},
    onSosTapped: (List<String>) -> Unit = {},
    onMapTapped: (LatLng) -> Unit = {},
    onReady: (MapView, MapLibreMap) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val hazardsTapped by rememberUpdatedState(onHazardsTapped)
    val safeZonesTapped by rememberUpdatedState(onSafeZonesTapped)
    val blockedRoadsTapped by rememberUpdatedState(onBlockedRoadsTapped)
    val sosTapped by rememberUpdatedState(onSosTapped)
    val mapTapped by rememberUpdatedState(onMapTapped)
    val mapView = remember {
        MapLibre.getInstance(context)
        // Texture mode behaves correctly under navigation transitions.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true))
            .apply { onCreate(null) }
    }

    DisposableEffect(mapView, lifecycle) {
        var started = false
        var resumed = false
        var map: MapLibreMap? = null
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
            ready.cameraPosition = viewModel.camera ?: DEFAULT_CAMERA
            ready.uiSettings.compassGravity = Gravity.TOP or Gravity.START
            val reach = 24 * context.resources.displayMetrics.density
            ready.addOnMapClickListener { point ->
                val p = ready.projection.toScreenLocation(point)
                val area = RectF(p.x - reach, p.y - reach, p.x + reach, p.y + reach)
                val ids = ready.queryRenderedFeatures(area, SHELTER_LAYER)
                    .mapNotNull { it.getStringProperty("id") }
                viewModel.select(ids.distinct())
                safeZonesTapped(
                    ready.queryRenderedFeatures(area, SAFE_ZONE_LAYER)
                        .mapNotNull { it.getStringProperty("zone_id") }.distinct(),
                )
                hazardsTapped(
                    ready.queryRenderedFeatures(area, HAZARD_LAYER)
                        .mapNotNull { it.getStringProperty("hazard_id") }.distinct(),
                )
                blockedRoadsTapped(
                    ready.queryRenderedFeatures(area, BLOCKED_ROAD_LAYER, HAZARD_ROAD_LAYER)
                        .mapNotNull { it.getStringProperty("hazard_id") }.distinct(),
                )
                sosTapped(
                    ready.queryRenderedFeatures(area, SOS_LAYER)
                        .mapNotNull { it.getStringProperty("sos_id") }.distinct(),
                )
                mapTapped(point)
                true
            }
            onReady(mapView, ready)
        }
        onDispose {
            lifecycle.removeObserver(observer)
            map?.let { viewModel.camera = it.cameraPosition }
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }

    AndroidView({ mapView }, modifier)
}
