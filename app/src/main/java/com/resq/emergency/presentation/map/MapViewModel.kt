package com.resq.emergency.presentation.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.AdminSosItem
import com.resq.emergency.data.BlockedRoad
import com.resq.emergency.data.CachedShelters
import com.resq.emergency.data.GeocodedPlace
import com.resq.emergency.data.NominatimSearch
import com.resq.emergency.data.SafeZone
import com.resq.emergency.data.Shelter
import com.resq.emergency.data.userMessage
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition

data class MapState(
    val shelters: List<Shelter> = emptyList(),
    val fetchedAt: Long? = null,
    val fromCache: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val selectedIds: List<String> = emptyList(),
)

data class DisasterLayersState(
    val safeZones: List<SafeZone> = emptyList(),
    val safeZonesSyncedAt: Long? = null,
    val safeZonesFromCache: Boolean = false,
    val blockedRoads: List<BlockedRoad> = emptyList(),
    val blockedRoadsSyncedAt: Long? = null,
    val blockedRoadsFromCache: Boolean = false,
    val adminSosItems: List<AdminSosItem> = emptyList(),
    val filters: MapLayerFilters = MapLayerFilters(),
    val darkMapStyle: Boolean? = null, // null follows system theme
    val lastPollAtMs: Long? = null,
)

data class MapSearchResult(
    val title: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val shelterId: String? = null,
    val safeZoneId: String? = null,
)

data class MapSearchState(
    val query: String = "",
    val searching: Boolean = false,
    val results: List<MapSearchResult> = emptyList(),
)

val Shelter.hasValidLocation: Boolean
    get() = latitude != null && longitude != null &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0

fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLon / 2) * sin(dLon / 2)
    return 2.0 * r * asin(minOf(1.0, sqrt(a)))
}

class MapViewModel(app: Application) : AndroidViewModel(app) {
    private val resqApp = app as ResQApplication
    private val repository = resqApp.shelters
    private val safeZoneRepo = resqApp.safeZones
    private val blockedRoadRepo = resqApp.blockedRoads

    private val _state = MutableStateFlow(MapState())
    val state = _state.asStateFlow()

    private val _layers = MutableStateFlow(DisasterLayersState())
    val layers = _layers.asStateFlow()

    private val _search = MutableStateFlow(MapSearchState())
    val search = _search.asStateFlow()

    /** Kept so the view returns to the same place after switching tabs. */
    var camera: CameraPosition? = null

    fun refresh() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            if (_state.value.fetchedAt == null) repository.cached()?.let { show(it, fromCache = true) }
            try {
                show(repository.refreshAll(), fromCache = false)
                _state.update { it.copy(loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, fromCache = it.fetchedAt != null, error = e.userMessage())
                }
            }
        }
    }

    fun refreshDisasterLayers(
        minLat: Double = -90.0,
        maxLat: Double = 90.0,
        minLon: Double = -180.0,
        maxLon: Double = 180.0,
        isAdmin: Boolean = false,
    ) {
        viewModelScope.launch {
            if (_layers.value.safeZonesSyncedAt == null) {
                safeZoneRepo.cached()?.let { cached ->
                    _layers.update {
                        it.copy(
                            safeZones = cached.value,
                            safeZonesSyncedAt = cached.savedAtMs,
                            safeZonesFromCache = true,
                        )
                    }
                }
            }
            if (_layers.value.blockedRoadsSyncedAt == null) {
                blockedRoadRepo.cached()?.let { cached ->
                    _layers.update {
                        it.copy(
                            blockedRoads = cached.value,
                            blockedRoadsSyncedAt = cached.savedAtMs,
                            blockedRoadsFromCache = true,
                        )
                    }
                }
            }
            val now = System.currentTimeMillis()
            var anySuccess = false
            runCatching { safeZoneRepo.inViewport(minLat, maxLat, minLon, maxLon) }.onSuccess { page ->
                anySuccess = true
                _layers.update {
                    it.copy(safeZones = page.items, safeZonesSyncedAt = now, safeZonesFromCache = false)
                }
                if (minLat == -90.0 && maxLat == 90.0) {
                    runCatching { safeZoneRepo.refreshAll() }
                }
            }
            runCatching { blockedRoadRepo.inViewport(minLat, maxLat, minLon, maxLon) }.onSuccess { page ->
                anySuccess = true
                _layers.update {
                    it.copy(
                        blockedRoads = page.items,
                        blockedRoadsSyncedAt = now,
                        blockedRoadsFromCache = false,
                    )
                }
                if (minLat == -90.0 && maxLat == 90.0) {
                    runCatching { blockedRoadRepo.refreshAll() }
                }
            }
            if (isAdmin) {
                runCatching { resqApp.auth.currentUser() } // no-op if cached, ignore
                runCatching {
                    resqApp.community // keep ref
                }
            }
            if (anySuccess) {
                _layers.update { it.copy(lastPollAtMs = now) }
            }
        }
    }

    suspend fun refreshAdminSosIfAuthorized(isAdmin: Boolean, fetchAdminSos: suspend () -> List<AdminSosItem>) {
        if (!isAdmin) return
        runCatching { fetchAdminSos() }.onSuccess { items ->
            _layers.update { it.copy(adminSosItems = items) }
        }
    }

    fun setFilters(transform: (MapLayerFilters) -> MapLayerFilters) {
        _layers.update { it.copy(filters = transform(it.filters)) }
    }

    fun toggleMapTheme(currentIsDark: Boolean) {
        _layers.update { state ->
            val current = state.darkMapStyle ?: currentIsDark
            state.copy(darkMapStyle = !current)
        }
    }

    fun setSearchQuery(q: String) {
        val local = localSearchMatches(q)
        _search.update { it.copy(query = q, results = local) }
    }

    fun clearSearch() {
        _search.value = MapSearchState()
    }

    fun runSearch() {
        val q = _search.value.query.trim()
        if (q.length < 2) return
        val local = localSearchMatches(q)
        _search.update { it.copy(searching = true, results = local) }
        viewModelScope.launch {
            val remote: List<GeocodedPlace> = NominatimSearch.search(q)
            val combined = local + remote.map { place ->
                MapSearchResult(
                    title = place.displayName.substringBefore(','),
                    subtitle = place.displayName,
                    latitude = place.latitude,
                    longitude = place.longitude,
                )
            }
            _search.update { it.copy(searching = false, results = combined.distinctBy { r -> "${r.latitude}:${r.longitude}:${r.title}" }) }
        }
    }

    private fun localSearchMatches(raw: String): List<MapSearchResult> {
        val q = raw.trim()
        if (q.length < 2) return emptyList()
        val shelterHits = _state.value.shelters
            .filter { it.hasValidLocation && (it.name.contains(q, true) || it.address.contains(q, true)) }
            .take(5)
            .map {
                MapSearchResult(
                    title = it.name,
                    subtitle = "Shelter · ${it.address}",
                    latitude = it.latitude!!,
                    longitude = it.longitude!!,
                    shelterId = it.id,
                )
            }
        val zoneHits = _layers.value.safeZones
            .filter { it.name.contains(q, true) || it.description.contains(q, true) }
            .take(3)
            .map {
                MapSearchResult(
                    title = it.name,
                    subtitle = "Verified Safe Zone",
                    latitude = it.latitude,
                    longitude = it.longitude,
                    safeZoneId = it.id,
                )
            }
        return shelterHits + zoneHits
    }

    fun select(ids: List<String>) = _state.update { it.copy(selectedIds = ids) }

    private fun show(data: CachedShelters, fromCache: Boolean) = _state.update {
        it.copy(shelters = data.items, fetchedAt = data.fetchedAt, fromCache = fromCache)
    }
}
