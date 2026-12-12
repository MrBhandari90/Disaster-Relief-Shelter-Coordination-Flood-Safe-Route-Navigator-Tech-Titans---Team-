package com.resq.emergency.presentation.hazards

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.Hazard
import com.resq.emergency.data.HazardRequest
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

val CATEGORIES = listOf(
    "FLOOD" to "Flood", "ROAD_BLOCKAGE" to "Road blockage", "BRIDGE_DAMAGE" to "Bridge damage",
    "DEBRIS" to "Debris", "LANDSLIDE" to "Landslide", "OTHER" to "Other",
)
val SEVERITIES = listOf("LOW" to "Low", "MODERATE" to "Moderate", "HIGH" to "High", "CRITICAL" to "Critical")
const val MIN_DESCRIPTION = 3
const val MAX_DESCRIPTION = 1000
/** A report must not be placed from a rough position. */
private const val MAX_ACCURACY_METRES = 100f

fun categoryLabel(value: String) = CATEGORIES.firstOrNull { it.first == value }?.second ?: value
fun severityLabel(value: String) = SEVERITIES.firstOrNull { it.first == value }?.second ?: value

/** Plain-language status; PENDING is never presented as confirmed. */
fun statusLabel(status: String) = when (status) {
    "PENDING" -> "Pending review (unconfirmed, not used for routing)"
    "VERIFIED" -> "Verified"
    "REJECTED" -> "Rejected"
    "EXPIRED" -> "Expired"
    else -> status
}

data class Place(val latitude: Double, val longitude: Double, val fromGps: Boolean, val accuracyM: Int?)

data class HazardMapState(
    val items: List<Hazard> = emptyList(),
    /** Fingerprint of the verified hazards the server is using; null until first loaded. */
    val revision: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val truncated: Boolean = false,
    val loadedAt: Long? = null,
)

data class ReportForm(
    val category: String? = null,
    val severity: String? = null,
    val description: String = "",
    val place: Place? = null,
    val locating: Boolean = false,
    val submitting: Boolean = false,
    val error: String? = null,
    /** The report exactly as the server returned it after a successful submission. */
    val submitted: Hazard? = null,
    /** True while the map screen is waiting for the user to tap a pin position. */
    val pinMode: Boolean = false,
    val pinDraft: Place? = null,
) {
    val descriptionLength get() = description.trim().length
    val descriptionValid get() = descriptionLength in MIN_DESCRIPTION..MAX_DESCRIPTION
    val canSubmit get() = category != null && severity != null && descriptionValid &&
        place != null && !submitting && !locating
}

data class HistoryState(
    val items: List<Hazard> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val loaded: Boolean = false,
)

/** Shared by the map and the report screens, so it lives at activity level. */
class HazardViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).hazards

    private val _map = MutableStateFlow(HazardMapState())
    val map = _map.asStateFlow()
    private val _form = MutableStateFlow(ReportForm())
    val form = _form.asStateFlow()
    private val _history = MutableStateFlow(HistoryState())
    val history = _history.asStateFlow()

    private var viewport: DoubleArray? = null // minLat, maxLat, minLon, maxLon
    private var loadJob: Job? = null
    private var locateJob: Job? = null

    // ---- map data ----

    fun load(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double) {
        // At low zoom the visible region can extend past the valid coordinate range.
        viewport = doubleArrayOf(
            minLat.coerceIn(-90.0, 90.0), maxLat.coerceIn(-90.0, 90.0),
            minLon.coerceIn(-180.0, 180.0), maxLon.coerceIn(-180.0, 180.0),
        )
        reload()
    }

    /** Manual refresh, and the target of the periodic check. */
    fun reload() {
        val v = viewport ?: return
        loadJob?.cancel()
        _map.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                val page = repository.inViewport(v[0], v[1], v[2], v[3])
                _map.update {
                    HazardMapState(page.items, page.revision, false, null, page.truncated, System.currentTimeMillis())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the last data on screen, but say it could not be refreshed.
                _map.update { it.copy(loading = false, error = "Hazard data could not be refreshed. ${e.userMessage()}") }
            }
        }
    }

    /** Cheap check: reload only if the server's verified hazard set has changed. */
    fun poll() {
        if (_map.value.loading) return
        viewModelScope.launch {
            try {
                if (repository.revision() != _map.value.revision) reload()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Silent: the next poll or a manual refresh will try again.
            }
        }
    }

    // ---- report form ----

    fun setCategory(value: String) = _form.update { it.copy(category = value, error = null) }
    fun setSeverity(value: String) = _form.update { it.copy(severity = value, error = null) }
    fun setDescription(value: String) =
        _form.update { it.copy(description = value.take(MAX_DESCRIPTION + 50), error = null) }

    fun fail(message: String) = _form.update { it.copy(locating = false, error = message) }

    /** The caller must already hold precise location permission. */
    fun useCurrentLocation() {
        locateJob?.cancel()
        _form.update { it.copy(locating = true, error = null) }
        locateJob = viewModelScope.launch {
            try {
                val fix = currentLocation(getApplication(), fineGranted = true)
                if (fix == null || !fix.hasAccuracy() || fix.accuracy > MAX_ACCURACY_METRES) {
                    _form.update {
                        it.copy(locating = false, error = "Your location is unavailable or not precise enough. " +
                            "Turn on location and try again, or choose the position on the map.")
                    }
                } else {
                    val place = Place(fix.latitude, fix.longitude, true, fix.accuracy.toInt())
                    _form.update { it.copy(locating = false, place = place) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(locating = false, error = "Could not read your location.") }
            }
        }
    }

    fun startPin() = _form.update { it.copy(pinMode = true, pinDraft = it.place?.takeIf { p -> !p.fromGps }) }
    fun movePin(latitude: Double, longitude: Double) =
        _form.update { if (it.pinMode) it.copy(pinDraft = Place(latitude, longitude, false, null)) else it }

    fun confirmPin() = _form.update {
        it.copy(pinMode = false, place = it.pinDraft ?: it.place, pinDraft = null)
    }

    fun cancelPin() = _form.update { it.copy(pinMode = false, pinDraft = null) }

    fun submit() {
        val f = _form.value
        if (!f.canSubmit) return
        _form.update { it.copy(submitting = true, error = null, submitted = null) }
        viewModelScope.launch {
            try {
                val saved = repository.submit(
                    HazardRequest(f.category!!, f.severity!!, f.description.trim(), f.place!!.latitude, f.place.longitude),
                )
                // Success is shown only because the server returned the stored report.
                _form.value = ReportForm(submitted = saved)
                loadHistory()
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(submitting = false, error = "Not submitted. ${e.userMessage()}") }
            }
        }
    }

    fun dismissResult() = _form.update { it.copy(submitted = null) }

    fun loadHistory() {
        _history.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val page = repository.mine()
                _history.value = HistoryState(page.items, loaded = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _history.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }
}
