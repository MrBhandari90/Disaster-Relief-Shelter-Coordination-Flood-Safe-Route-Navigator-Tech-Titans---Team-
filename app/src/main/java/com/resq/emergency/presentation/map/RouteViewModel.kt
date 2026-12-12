package com.resq.emergency.presentation.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.Hazard
import com.resq.emergency.data.HazardRealtimeEvent
import com.resq.emergency.data.Route
import com.resq.emergency.data.SavedRoute
import com.resq.emergency.data.Shelter
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.userMessage
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A route must not start from a rough position. */
private const val MAX_ACCURACY_METRES = 100f
private const val FALLBACK_BUFFER_METRES = 35.0
private const val NO_REACHABLE_MSG =
    "No accessible shelter can currently be reached safely. " +
        "Contact emergency services or follow instructions from local authorities."

fun distanceToPolylineMetres(lat: Double, lon: Double, coordinates: List<List<Double>>): Double {
    if (coordinates.isEmpty()) return Double.POSITIVE_INFINITY
    val radLat = Math.toRadians(lat)
    val mPerDegLat = 111_132.92
    val mPerDegLon = 111_412.84 * cos(radLat).coerceAtLeast(0.01)

    fun localXY(pLat: Double, pLon: Double): Pair<Double, Double> =
        (pLon - lon) * mPerDegLon to (pLat - lat) * mPerDegLat

    if (coordinates.size == 1) {
        val (x, y) = localXY(coordinates[0][1], coordinates[0][0])
        return hypot(x, y)
    }

    var best = Double.POSITIVE_INFINITY
    for (i in 0 until coordinates.size - 1) {
        val a = coordinates[i]
        val b = coordinates[i + 1]
        val (ax, ay) = localXY(a[1], a[0])
        val (bx, by) = localXY(b[1], b[0])
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        val t = if (lenSq <= 1e-9) 0.0 else ((-ax * dx - ay * dy) / lenSq).coerceIn(0.0, 1.0)
        best = minOf(best, hypot(ax + t * dx, ay + t * dy))
    }
    return best
}

data class RouteState(
    val loading: Boolean = false,
    val recalculating: Boolean = false,
    val route: Route? = null,
    val previousUnsuitableRoute: Route? = null,
    val alternativeSuggestion: Route? = null,
    val error: String? = null,
    /** Latitude and longitude the route was requested from. */
    val origin: Pair<Double, Double>? = null,
    /** Original selected destination preserved across dynamic hazard recalculations. */
    val selectedShelterId: String? = null,
    val selectedShelterName: String? = null,
    /** Notification banner shown during or after dynamic recalculation. */
    val notice: String? = null,
    val savedAt: Long? = null,
    val lastHazardSyncAtMs: Long? = null,
    val hazardOutdated: Boolean = false,
)

/** The headcount, or null if the text is not a whole number from 1 to 1000. */
fun parseHeadcount(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..1000 }

class RouteViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).routes
    private val _state = MutableStateFlow(RouteState())
    val state = _state.asStateFlow()

    private val requestSeq = AtomicLong(0L)
    private var job: Job? = null
    private var lastHeadcount: Int? = null
    private var lastShelterId: String? = null
    private var lastShelterName: String? = null
    private var userId: String? = null
    private var latestLocation: Pair<Double, Double>? = null
    private var lastHandledRevision: String? = null
    private var wasOffline: Boolean = false

    /** Shows this account's last successful route, clearly marked as saved. */
    fun bind(id: String) {
        if (userId == id) return
        userId = id
        job?.cancel()
        requestSeq.incrementAndGet()
        _state.value = RouteState()
        job = viewModelScope.launch {
            saved(null)?.let { _state.value = it }
        }
    }

    private suspend fun saved(error: String?): RouteState? {
        val cached = userId?.let { repository.saved(it) } ?: return null
        val value = cached.value
        return RouteState(
            route = value.route,
            origin = value.latitude to value.longitude,
            selectedShelterId = value.route.shelterId,
            selectedShelterName = value.route.shelterName,
            savedAt = cached.savedAtMs,
            error = error,
            hazardOutdated = true,
        )
    }

    /** The route the camera was last fitted to, so returning to the map does not move it. */
    var fittedRoute: String? = null

    fun updateCurrentLocation(latitude: Double, longitude: Double, accuracyM: Float?) {
        if (accuracyM != null && accuracyM > MAX_ACCURACY_METRES) return
        latestLocation = latitude to longitude
    }

    private suspend fun fetchRoute(
        latitude: Double,
        longitude: Double,
        headcount: Int?,
        shelterId: String?,
    ): Route = if (shelterId != null) {
        repository.toShelter(shelterId, latitude, longitude, headcount)
    } else {
        repository.nearestShelter(latitude, longitude, headcount)
    }

    /**
     * Initial shortest-path request. Preserves [shelterId] as the active target for subsequent
     * real-time recalculations unless all routes to it are blocked and the user chooses an alternative.
     */
    fun find(headcount: Int?, shelterId: String? = null, shelterName: String? = null) {
        lastHeadcount = headcount
        lastShelterId = shelterId
        lastShelterName = shelterName
        lastHandledRevision = null
        val seq = requestSeq.incrementAndGet()
        job?.cancel()
        _state.value = RouteState(
            loading = true,
            selectedShelterId = shelterId,
            selectedShelterName = shelterName,
        )
        job = viewModelScope.launch {
            val result = try {
                val fix = currentLocation(getApplication(), fineGranted = true)
                if (fix == null || !fix.hasAccuracy() || fix.accuracy > MAX_ACCURACY_METRES) {
                    RouteState(
                        error = "Your location is unavailable or not precise enough. " +
                            "Check that location is on and try again. No route was calculated.",
                    )
                } else {
                    latestLocation = fix.latitude to fix.longitude
                    val route = fetchRoute(fix.latitude, fix.longitude, headcount, shelterId)
                    lastShelterId = route.shelterId
                    lastShelterName = route.shelterName
                    lastHandledRevision = route.safety.hazardRevision
                    userId?.let { repository.save(it, SavedRoute(route, fix.latitude, fix.longitude)) }
                    RouteState(
                        route = route,
                        origin = fix.latitude to fix.longitude,
                        selectedShelterId = route.shelterId,
                        selectedShelterName = route.shelterName,
                        lastHazardSyncAtMs = System.currentTimeMillis(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                wasOffline = true
                val offline = "Offline: live hazard updates are unavailable. ${e.userMessage()}"
                saved(offline) ?: RouteState(error = offline, hazardOutdated = true)
            } catch (e: Exception) {
                if (shelterId != null && e.userMessage().contains("No road route", ignoreCase = true)) {
                    searchAlternativeAfterBlock(
                        blockedShelterName = shelterName ?: "selected shelter",
                        origin = latestLocation,
                        unsuitable = null,
                        seq = seq,
                    )
                } else {
                    userId?.let { repository.forget(it) }
                    RouteState(error = e.userMessage())
                }
            }
            if (seq == requestSeq.get()) {
                _state.value = result
            }
        }
    }

    /** Real-time WebSocket event handler during active navigation. */
    fun onHazardEvent(event: HazardRealtimeEvent) {
        val current = _state.value
        val active = current.route
        val rev = event.revision

        if (event.eventType == "CONNECTED") {
            _state.update { it.copy(lastHazardSyncAtMs = System.currentTimeMillis(), hazardOutdated = false) }
            if (active != null && rev != null && active.safety.hazardRevision != null && rev != active.safety.hazardRevision) {
                evaluateRestHazards(emptyList(), rev, System.currentTimeMillis(), fromCache = false)
            }
            return
        }

        if (event.eventType == "HAZARD_PENDING") {
            // Pending reports remain unverified warnings and never silently alter confirmed road closures.
            return
        }

        if (event.eventType == "HAZARD_CONFIRMED") {
            if (rev != null && rev == lastHandledRevision) return
            if (active == null) return
            if (!isRouteAffected(active, event)) {
                // Unrelated hazard outside the active route: update sync stamp without recalculating.
                lastHandledRevision = rev
                _state.update { it.copy(lastHazardSyncAtMs = System.currentTimeMillis()) }
                return
            }
            lastHandledRevision = rev
            recalculate(
                cause = "Confirmed hazard",
                banner = "Confirmed hazard detected ahead. Recalculating route...",
                successBanner = "Alternative route found. Navigation updated.",
                keepViewport = true,
            )
            return
        }

        if (event.eventType == "HAZARD_RESOLVED") {
            if (rev != null && rev == lastHandledRevision) return
            lastHandledRevision = rev
            if (active != null && (active.safety.hazardPenaltiesApplied || active.safety.hazardRevision != rev)) {
                recalculate(
                    cause = "Hazard resolved",
                    banner = "Road reopened. Checking shorter route to ${lastShelterName ?: "shelter"}...",
                    successBanner = "Alternative route found. Navigation updated.",
                    keepViewport = true,
                )
            } else if (active == null && lastShelterId != null && (current.alternativeSuggestion != null || current.error != null)) {
                recalculate(
                    cause = "Hazard resolved",
                    banner = "Road reopened. Rechecking route to ${lastShelterName ?: "selected shelter"}...",
                    successBanner = "Route to ${lastShelterName ?: "selected shelter"} restored.",
                    keepViewport = true,
                )
            }
        }
    }

    /** Fallback REST sync reconciliation (runs when WS missed events or reconnected after offline). */
    fun evaluateRestHazards(
        hazards: List<Hazard>,
        revision: String?,
        syncedAtMs: Long?,
        fromCache: Boolean,
    ) {
        if (fromCache) {
            wasOffline = true
            if (_state.value.route != null) {
                _state.update {
                    it.copy(
                        hazardOutdated = true,
                        lastHazardSyncAtMs = syncedAtMs ?: it.lastHazardSyncAtMs,
                    )
                }
            }
            return
        }

        val current = _state.value
        val active = current.route ?: return
        val restored = wasOffline || current.savedAt != null
        wasOffline = false
        val revChanged = revision != null && active.safety.hazardRevision != null &&
            revision != active.safety.hazardRevision && revision != lastHandledRevision

        if (!revChanged && !restored) {
            _state.update {
                it.copy(lastHazardSyncAtMs = syncedAtMs ?: System.currentTimeMillis(), hazardOutdated = false)
            }
            return
        }

        val confirmedIntersection = hazards.any { h ->
            h.status == "VERIFIED" &&
                h.severity.uppercase() in setOf("HIGH", "CRITICAL", "MODERATE") &&
                distanceToPolylineMetres(h.latitude, h.longitude, active.geometry.coordinates) <= FALLBACK_BUFFER_METRES
        }

        if (confirmedIntersection || restored || active.safety.hazardPenaltiesApplied) {
            lastHandledRevision = revision
            recalculate(
                cause = if (confirmedIntersection) "Confirmed hazard" else "Hazard update",
                banner = if (confirmedIntersection) {
                    "Confirmed hazard detected ahead. Recalculating route..."
                } else {
                    "Synchronizing route with latest hazard data..."
                },
                successBanner = "Alternative route found. Navigation updated.",
                keepViewport = true,
            )
        } else {
            lastHandledRevision = revision
            _state.update {
                it.copy(lastHazardSyncAtMs = syncedAtMs ?: System.currentTimeMillis(), hazardOutdated = false)
            }
        }
    }

    private fun isRouteAffected(route: Route, event: HazardRealtimeEvent): Boolean {
        if (route.segmentIds.isNotEmpty() && event.segmentIds.isNotEmpty()) {
            val activeSegs = route.segmentIds.toHashSet()
            if (event.segmentIds.any { it in activeSegs }) return true
            return false
        }
        val lat = event.latitude ?: return true
        val lon = event.longitude ?: return true
        return distanceToPolylineMetres(lat, lon, route.geometry.coordinates) <= FALLBACK_BUFFER_METRES
    }

    fun checkDestination(shelters: List<Shelter>) {
        val route = _state.value.route ?: return
        val now = shelters.find { it.id == route.shelterId }
        if (!destinationEligible(now?.isOpen, now?.resources?.beds?.available, lastHeadcount)) {
            recalculate(
                cause = "Shelter availability",
                banner = "Selected shelter availability changed. Recalculating...",
                successBanner = "Route updated.",
                keepViewport = false,
            )
        }
    }

    fun recalculate(
        cause: String = "Hazard information",
        banner: String = "Confirmed hazard detected ahead. Recalculating route...",
        successBanner: String = "Alternative route found. Navigation updated.",
        keepViewport: Boolean = true,
    ) {
        val previous = _state.value.route
        val originToUse = latestLocation ?: _state.value.origin ?: return
        val targetId = lastShelterId
        val targetName = lastShelterName
        val seq = requestSeq.incrementAndGet()
        job?.cancel()
        _state.update {
            it.copy(
                loading = true,
                recalculating = true,
                error = null,
                alternativeSuggestion = null,
                notice = banner,
            )
        }
        job = viewModelScope.launch {
            val next = try {
                val updated = fetchRoute(originToUse.first, originToUse.second, lastHeadcount, targetId)
                lastHandledRevision = updated.safety.hazardRevision
                userId?.let { repository.save(it, SavedRoute(updated, originToUse.first, originToUse.second)) }
                if (keepViewport) fittedRoute = updated.calculatedAt
                RouteState(
                    route = updated,
                    previousUnsuitableRoute = if (previous != null && previous.geometry.coordinates != updated.geometry.coordinates) previous else null,
                    origin = originToUse,
                    selectedShelterId = updated.shelterId,
                    selectedShelterName = updated.shelterName,
                    notice = successBanner,
                    lastHazardSyncAtMs = System.currentTimeMillis(),
                    hazardOutdated = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                wasOffline = true
                // Keep cached route and alert user without losing route or breaking server state.
                _state.value.copy(
                    loading = false,
                    recalculating = false,
                    hazardOutdated = true,
                    notice = "Live hazard updates unavailable while offline. Preserving last route.",
                )
            } catch (e: Exception) {
                val msg = e.userMessage()
                if (targetId != null && (msg.contains("No road route", true) || msg.contains("NO_ROUTE", true))) {
                    searchAlternativeAfterBlock(
                        blockedShelterName = targetName ?: "selected shelter",
                        origin = originToUse,
                        unsuitable = previous,
                        seq = seq,
                    )
                } else {
                    userId?.let { repository.forget(it) }
                    RouteState(
                        route = null,
                        previousUnsuitableRoute = previous,
                        origin = originToUse,
                        selectedShelterId = targetId,
                        selectedShelterName = targetName,
                        error = "$cause changed and the previous route was removed. $msg",
                    )
                }
            }
            if (seq == requestSeq.get()) {
                _state.value = next
            }
        }
    }

    private suspend fun searchAlternativeAfterBlock(
        blockedShelterName: String,
        origin: Pair<Double, Double>?,
        unsuitable: Route?,
        seq: Long,
    ): RouteState {
        userId?.let { repository.forget(it) }
        val start = origin ?: currentLocation(getApplication(), fineGranted = true)?.let {
            it.latitude to it.longitude
        }
        if (start == null) {
            return RouteState(
                route = null,
                previousUnsuitableRoute = unsuitable,
                error = NO_REACHABLE_MSG,
            )
        }
        if (seq == requestSeq.get()) {
            _state.update {
                it.copy(
                    route = null,
                    previousUnsuitableRoute = unsuitable,
                    loading = true,
                    recalculating = true,
                    notice = "No available route to the selected shelter. Searching for accessible alternatives.",
                )
            }
        }
        return try {
            val alt = repository.nearestShelter(start.first, start.second, lastHeadcount)
            RouteState(
                route = null,
                previousUnsuitableRoute = unsuitable,
                alternativeSuggestion = alt,
                origin = start,
                selectedShelterId = lastShelterId,
                selectedShelterName = blockedShelterName,
                notice = "No available route to $blockedShelterName. Accessible alternative shelter found: ${alt.shelterName}.",
                lastHazardSyncAtMs = System.currentTimeMillis(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            RouteState(
                route = null,
                previousUnsuitableRoute = unsuitable,
                origin = start,
                selectedShelterId = lastShelterId,
                selectedShelterName = blockedShelterName,
                error = NO_REACHABLE_MSG,
            )
        }
    }

    fun acceptAlternativeSuggestion() {
        val alt = _state.value.alternativeSuggestion ?: return
        val origin = _state.value.origin ?: return
        lastShelterId = alt.shelterId
        lastShelterName = alt.shelterName
        lastHandledRevision = alt.safety.hazardRevision
        fittedRoute = null
        viewModelScope.launch {
            userId?.let { repository.save(it, SavedRoute(alt, origin.first, origin.second)) }
        }
        _state.value = RouteState(
            route = alt,
            previousUnsuitableRoute = _state.value.previousUnsuitableRoute,
            origin = origin,
            selectedShelterId = alt.shelterId,
            selectedShelterName = alt.shelterName,
            notice = "Switched navigation to ${alt.shelterName}.",
            lastHazardSyncAtMs = System.currentTimeMillis(),
        )
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun fail(message: String) {
        job?.cancel()
        requestSeq.incrementAndGet()
        _state.value = RouteState(error = message)
    }

    fun clear() {
        job?.cancel()
        requestSeq.incrementAndGet()
        fittedRoute = null
        lastShelterId = null
        lastShelterName = null
        lastHandledRevision = null
        _state.value = RouteState()
    }
}
