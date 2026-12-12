package com.resq.emergency.presentation.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.Route
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.userMessage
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
)

/** The headcount, or null if the text is not a whole number from 1 to 1000. */
fun parseHeadcount(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..1000 }

class RouteViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).routes
    private val _state = MutableStateFlow(RouteState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var lastHeadcount: Int? = null

    /** The route the camera was last fitted to, so returning to the map does not move it. */
    var fittedRoute: String? = null

    /** The caller must already hold precise location permission. */
    fun find(headcount: Int?) {
        lastHeadcount = headcount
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
                    val route = repository.nearestShelter(fix.latitude, fix.longitude, headcount)
                    RouteState(route = route, origin = fix.latitude to fix.longitude)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RouteState(error = e.userMessage())
            }
        }
    }

    /**
     * Called when verified hazards changed. Re-requests the route from the same start point.
     * If nothing suitable remains, the old route is removed and the reason is shown.
     */
    fun recalculate() {
        val origin = _state.value.origin ?: return
        if (_state.value.route == null || _state.value.loading) return
        job?.cancel()
        _state.value = _state.value.copy(loading = true, error = null, notice = null)
        job = viewModelScope.launch {
            _state.value = try {
                val route = repository.nearestShelter(origin.first, origin.second, lastHeadcount)
                RouteState(
                    route = route, origin = origin,
                    notice = "Hazard information changed, so this route was recalculated.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RouteState(
                    error = "Hazard information changed and the previous route was removed. " +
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
        _state.value = RouteState()
    }
}
