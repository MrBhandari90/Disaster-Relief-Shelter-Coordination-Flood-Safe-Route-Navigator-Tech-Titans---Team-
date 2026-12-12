package com.resq.emergency.presentation.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.Route
import com.resq.emergency.data.SavedRoute
import com.resq.emergency.data.Shelter
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.userMessage
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A route must not start from a rough position. */
private const val MAX_ACCURACY_METRES = 100f

data class RouteState(
    val loading: Boolean = false,
    val route: Route? = null,
    val error: String? = null,
    /** Latitude and longitude the route was requested from. */
    val origin: Pair<Double, Double>? = null,
    /** Set when the route was recalculated or lost because hazard information changed. */
    val notice: String? = null,
    /** Set when the route shown is a saved copy: the time it was saved. */
    val savedAt: Long? = null,
)

/** The headcount, or null if the text is not a whole number from 1 to 1000. */
fun parseHeadcount(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..1000 }

class RouteViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).routes
    private val _state = MutableStateFlow(RouteState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var lastHeadcount: Int? = null
    private var lastShelterId: String? = null
    private var userId: String? = null

    /** Shows this account's last successful route, clearly marked as saved. */
    fun bind(id: String) {
        if (userId == id) return
        userId = id
        job?.cancel()
        _state.value = RouteState()
        job = viewModelScope.launch {
            saved(null)?.let { _state.value = it }
        }
    }

    private suspend fun saved(error: String?): RouteState? {
        val cached = userId?.let { repository.saved(it) } ?: return null
        val value = cached.value
        return RouteState(
            route = value.route, origin = value.latitude to value.longitude,
            savedAt = cached.savedAtMs, error = error,
        )
    }

    /** The route the camera was last fitted to, so returning to the map does not move it. */
    var fittedRoute: String? = null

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
     * The caller must already hold precise location permission.
     * When [shelterId] is provided, routes to that shelter; otherwise finds the nearest safe shelter.
     */
    fun find(headcount: Int?, shelterId: String? = null) {
        lastHeadcount = headcount
        lastShelterId = shelterId
        job?.cancel()
        // The previous route is removed at once, so a failure never leaves it on screen.
        _state.value = RouteState(loading = true)
        job = viewModelScope.launch {
            _state.value = try {
                val fix = currentLocation(getApplication(), fineGranted = true)
                if (fix == null || !fix.hasAccuracy() || fix.accuracy > MAX_ACCURACY_METRES) {
                    RouteState(
                        error = "Your location is unavailable or not precise enough. " +
                            "Check that location is on and try again. No route was calculated.",
                    )
                } else {
                    val route = fetchRoute(fix.latitude, fix.longitude, headcount, shelterId)
                    userId?.let { repository.save(it, SavedRoute(route, fix.latitude, fix.longitude)) }
                    RouteState(route = route, origin = fix.latitude to fix.longitude)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                val offline = "New offline routes are unavailable. ${e.userMessage()}"
                saved(offline) ?: RouteState(error = offline)
            } catch (e: Exception) {
                // The server answered that there is no route: an older one must not come back.
                userId?.let { repository.forget(it) }
                RouteState(error = e.userMessage())
            }
        }
    }

    /**
     * Called when verified hazards or shelter availability changed. Re-requests the route from the same start point.
     * If nothing suitable remains, the old route is removed and the reason is shown.
     */
    fun checkDestination(shelters: List<Shelter>) {
        val route = _state.value.route ?: return
        val now = shelters.find { it.id == route.shelterId }
        if (!destinationEligible(now?.isOpen, now?.resources?.beds?.available, lastHeadcount)) {
            recalculate("Shelter availability")
        }
    }

    fun recalculate(cause: String = "Hazard information") {
        val origin = _state.value.origin ?: return
        if (_state.value.route == null || _state.value.loading) return
        val shelterId = lastShelterId
        job?.cancel()
        _state.value = _state.value.copy(loading = true, error = null, notice = null)
        job = viewModelScope.launch {
            _state.value = try {
                val route = fetchRoute(origin.first, origin.second, lastHeadcount, shelterId)
                userId?.let { repository.save(it, SavedRoute(route, origin.first, origin.second)) }
                RouteState(
                    route = route, origin = origin,
                    notice = "$cause changed, so this route was recalculated.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Conditions changed, so the saved copy is no longer acceptable either.
                userId?.let { repository.forget(it) }
                RouteState(
                    error = "$cause changed and the previous route was removed. " +
                        "${e.userMessage()} No safe-route guidance is available right now.",
                )
            }
        }
    }

    fun fail(message: String) {
        job?.cancel()
        _state.value = RouteState(error = message)
    }

    fun clear() {
        job?.cancel()
        fittedRoute = null
        lastShelterId = null
        _state.value = RouteState()
    }
}
