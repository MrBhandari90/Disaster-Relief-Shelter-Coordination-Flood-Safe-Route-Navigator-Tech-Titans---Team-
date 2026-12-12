package com.resq.emergency.presentation.sos

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.User
import com.resq.emergency.data.captureBestSosLocation
import com.resq.emergency.data.contacts.ConnectedContactEntity
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.lastKnownLocation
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
private const val FRESH_REUSE_MS = 60_000L

fun parseSosHeadcount(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..1000 }

data class Fix(
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float?,
    val capturedAtMs: Long,
    val isLastKnown: Boolean = false,
)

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
    private val application = app as ResQApplication
    private val repository = application.sos
    private val contactsRepo = application.contacts
    private val userId = MutableStateFlow<String?>(null)
    private val _form = MutableStateFlow(SosFormState())
    val form = _form.asStateFlow()

    val alerts: StateFlow<List<SosEntity>> = userId.filterNotNull().flatMapLatest { repository.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val transmissions: StateFlow<List<SosTransmissionEntity>> = userId.filterNotNull()
        .flatMapLatest { repository.observeTransmissions(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val connectedContacts: StateFlow<List<ConnectedContactEntity>> = userId.filterNotNull()
        .flatMapLatest { contactsRepo.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _activeStatusSosId = MutableStateFlow<String?>(null)
    val activeStatusSosId = _activeStatusSosId.asStateFlow()
    val communityProgress = application.community.creatorProgressBySos

    private var locateJob: Job? = null

    fun bind(id: String) {
        if (userId.value == id) return
        userId.value = id
        application.community.bindUser(id)
        repository.schedule()
        viewModelScope.launch { repository.retryEligibleSms() }
        refreshStatuses()
    }

    fun openStatus(sosId: String?) {
        _activeStatusSosId.value = sosId
    }

    fun setCategory(v: String) = _form.update { it.copy(category = v) }
    fun setHeadcount(v: String) = _form.update { it.copy(headcount = v.take(5)) }
    fun setNotes(v: String) = _form.update { it.copy(notes = v.take(MAX_NOTES + 50)) }
    fun clearLocation() = _form.update { it.copy(fix = null, locationMessage = null) }
    fun locationDenied() = _form.update {
        it.copy(locationMessage = "Location permission denied. You can still send the SOS without a location.")
    }

    /** Loads last known cached system position immediately if permitted and no fix is attached yet. */
    fun preloadLastKnownIfPermitted() {
        if (_form.value.fix != null || _form.value.locating) return
        val hasCoarse = ContextCompat.checkSelfPermission(application, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(application, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCoarse && !hasFine) return
        val last = lastKnownLocation(application, hasFine) ?: return
        _form.update {
            it.copy(
                fix = Fix(
                    latitude = last.latitude,
                    longitude = last.longitude,
                    accuracyM = if (last.hasAccuracy()) last.accuracy else null,
                    capturedAtMs = last.time,
                    isLastKnown = true,
                ),
            )
        }
    }

    /** The caller must already hold location permission. Bounded 15s fresh fix with last-known fallback. */
    fun captureLocation(fine: Boolean) {
        locateJob?.cancel()
        _form.update { it.copy(locating = true, locationMessage = "Finding your location…") }
        locateJob = viewModelScope.launch {
            try {
                val fresh = currentLocation(application, fine, timeoutMs = 15_000L)
                if (fresh != null) {
                    _form.update {
                        it.copy(
                            locating = false,
                            locationMessage = null,
                            fix = Fix(
                                fresh.latitude,
                                fresh.longitude,
                                if (fresh.hasAccuracy()) fresh.accuracy else null,
                                fresh.time,
                                isLastKnown = false,
                            ),
                        )
                    }
                } else {
                    val last = lastKnownLocation(application, fine)
                    _form.update {
                        if (last != null) {
                            it.copy(
                                locating = false,
                                locationMessage = "Fresh GPS fix unavailable; attached last known location.",
                                fix = Fix(
                                    last.latitude,
                                    last.longitude,
                                    if (last.hasAccuracy()) last.accuracy else null,
                                    last.time,
                                    isLastKnown = true,
                                ),
                            )
                        } else {
                            it.copy(
                                locating = false,
                                fix = null,
                                locationMessage = "No location: location may be switched off or signal too weak. You can still send SOS.",
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _form.update { it.copy(locating = false, locationMessage = "Could not read your location.") }
            }
        }
    }

    /**
     * Captures latest available location quickly (without blocking SOS indefinitely), saves locally,
     * launches SMS and server transmissions independently, and opens the delivery status screen.
     */
    fun confirmSend(user: User, descriptionOverride: String? = null) {
        val f = _form.value
        val count = parseSosHeadcount(f.headcount) ?: return
        if (f.sending) return
        locateJob?.cancel()
        val cleanNotes = (descriptionOverride ?: f.notes).trim().ifEmpty { null }
        _form.update { it.copy(sending = true, locating = false, message = null) }
        viewModelScope.launch {
            try {
                val resolvedFix = resolveFixForSos(f.fix)
                val id = repository.create(
                    senderId = user.id,
                    userName = user.fullName,
                    draft = SosDraft(
                        category = f.category,
                        headcount = count,
                        notes = cleanNotes,
                        latitude = resolvedFix?.latitude,
                        longitude = resolvedFix?.longitude,
                        accuracyM = resolvedFix?.accuracyM,
                        capturedAtMs = resolvedFix?.capturedAtMs,
                        locationIsLastKnown = resolvedFix?.isLastKnown ?: false,
                    ),
                )
                _form.value = SosFormState(fix = resolvedFix)
                _activeStatusSosId.value = id

                // Launch SMS and Server transmissions independently so neither blocks the other.
                launch { repository.dispatchSmsForSos(id) }
                launch {
                    val outcome = repository.send(id)
                    if (outcome == Outcome.RETRY_LATER) {
                        repository.schedule()
                    } else {
                        refreshStatuses()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(sending = false, message = "Could not save the alert: ${e.userMessage()}") }
            }
        }
    }

    private suspend fun resolveFixForSos(existing: Fix?): Fix? {
        val now = System.currentTimeMillis()
        if (existing != null && !existing.isLastKnown && now - existing.capturedAtMs <= FRESH_REUSE_MS) {
            return existing
        }
        val hasCoarse = ContextCompat.checkSelfPermission(application, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(application, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCoarse && !hasFine) return existing
        val capture = captureBestSosLocation(application, hasFine, timeoutMs = 4_500L)
        val loc = capture.location
        if (loc != null) {
            return Fix(
                latitude = loc.latitude,
                longitude = loc.longitude,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
                capturedAtMs = loc.time,
                isLastKnown = capture.isLastKnown,
            )
        }
        return existing
    }

    fun smsMessage(sos: SosEntity): String = repository.formattedMessage(sos)

    fun smsEnvironment(): SmsEnvironmentStatus = repository.smsEnvironment()

    fun retry(id: String) {
        viewModelScope.launch { repository.retry(id) }
    }

    fun retryTransmission(transmissionId: String) {
        viewModelScope.launch { repository.retryTransmission(transmissionId) }
    }

    fun retryEligibleSms() {
        viewModelScope.launch { repository.retryEligibleSms() }
    }

    fun refreshStatuses() {
        viewModelScope.launch {
            repository.retryEligibleSms()
            runCatching { repository.refreshStatuses() }
            alerts.value.mapNotNull { it.serverId }.forEach { serverId ->
                application.community.refreshCreatorProgress(serverId)
            }
        }
    }

    fun refreshCommunityProgress(serverId: String) {
        viewModelScope.launch {
            application.community.refreshCreatorProgress(serverId)
        }
    }

    fun resolveCommunitySos(serverId: String) {
        viewModelScope.launch {
            runCatching {
                application.community.resolveSos(serverId)
                repository.refreshStatuses()
            }
        }
    }
}
