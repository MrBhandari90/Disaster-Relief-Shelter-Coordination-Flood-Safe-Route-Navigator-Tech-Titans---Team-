package com.resq.emergency.presentation.sos

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.offline.Outcome
import com.resq.emergency.data.sos.*
import com.resq.emergency.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

val SOS_CATEGORIES = listOf(
    "MEDICAL" to "Medical", "TRAPPED" to "Trapped", "FLOOD" to "Flood",
    "FIRE" to "Fire", "SECURITY" to "Security", "OTHER" to "Other",
)
const val MAX_NOTES = 1000
const val STALE_LOCATION_MS = 5 * 60_000L

fun parseSosHeadcount(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..1000 }

data class Fix(val latitude: Double, val longitude: Double, val accuracyM: Float?, val capturedAtMs: Long)

data class SosFormState(
    val category: String = "OTHER",
    val headcount: String = "1",
    val notes: String = "",
    val fix: Fix? = null,
    val locating: Boolean = false,
    val locationMessage: String? = null,
    val sending: Boolean = false,
    val message: String? = null,
) {
    val valid get() = parseSosHeadcount(headcount) != null && notes.trim().length <= MAX_NOTES
}

@OptIn(ExperimentalCoroutinesApi::class)
class SosViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).sos
    private val userId = MutableStateFlow<String?>(null)
    private val _form = MutableStateFlow(SosFormState())
    val form = _form.asStateFlow()
    val alerts = userId.filterNotNull().flatMapLatest { repository.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<SosEntity>())
    private var locateJob: Job? = null

    fun bind(id: String) {
        if (userId.value == id) return
        userId.value = id
        repository.schedule()                       // pick up anything still pending
        refreshStatuses()
    }

    fun setCategory(v: String) = _form.update { it.copy(category = v) }
    fun setHeadcount(v: String) = _form.update { it.copy(headcount = v.take(5)) }
    fun setNotes(v: String) = _form.update { it.copy(notes = v.take(MAX_NOTES + 50)) }
    fun clearLocation() = _form.update { it.copy(fix = null, locationMessage = null) }
    fun locationDenied() = _form.update {
        it.copy(locationMessage = "Location permission denied. You can still send the SOS without a location.")
    }

    /** The caller must already hold location permission. One fix only; no tracking. */
    fun captureLocation(fine: Boolean) {
        locateJob?.cancel()
        _form.update { it.copy(locating = true, locationMessage = "Finding your location… (up to 30 s)") }
        locateJob = viewModelScope.launch {
            try {
                val loc = currentLocation(getApplication(), fine)
                _form.update {
                    if (loc == null) it.copy(
                        locating = false, fix = null,
                        locationMessage = "No location: location may be switched off, the signal too weak, " +
                            "or it timed out. You can send the SOS without a location.")
                    else it.copy(
                        locating = false, locationMessage = null,
                        fix = Fix(loc.latitude, loc.longitude,
                            if (loc.hasAccuracy()) loc.accuracy else null, loc.time))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(locating = false, locationMessage = "Could not read your location.") }
            }
        }
    }

    /** Saves to Room first (inside create), then tries to send. */
    fun confirmSend(senderId: String) {
        val f = _form.value
        val count = parseSosHeadcount(f.headcount) ?: return
        if (f.sending) return
        _form.update { it.copy(sending = true, message = null) }
        viewModelScope.launch {
            try {
                val id = repository.create(senderId, SosDraft(
                    f.category, count, f.notes.trim().ifEmpty { null },
                    f.fix?.latitude, f.fix?.longitude, f.fix?.accuracyM, f.fix?.capturedAtMs))
                _form.update { SosFormState(message = "Saved on this phone. Sending…") }
                val outcome = repository.send(id)
                _form.update { it.copy(message = when (outcome) {
                    Outcome.RECEIVED -> null
                    Outcome.RETRY_LATER -> "Saved locally — not sent. ResQ will retry when a connection is available."
                    Outcome.PAUSED -> "Saved locally — not sent. Sign in again to send it."
                    Outcome.STOP -> "The server did not accept this alert. See the details below."
                }) }
                if (outcome == Outcome.RETRY_LATER) repository.schedule()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(sending = false, message = "Could not save the alert: ${e.userMessage()}") }
            }
        }
    }

    fun retry(id: String) {
        viewModelScope.launch { repository.retry(id) }
    }

    fun refreshStatuses() {
        viewModelScope.launch { runCatching { repository.refreshStatuses() } }
    }
}
