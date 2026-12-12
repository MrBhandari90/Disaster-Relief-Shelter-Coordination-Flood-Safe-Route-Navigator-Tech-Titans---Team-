package com.resq.emergency.data.community

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.resq.emergency.data.AvailabilityOut
import com.resq.emergency.data.AvailabilityUpdateRequest
import com.resq.emergency.data.NearbyEmergencyDetail
import com.resq.emergency.data.NearbyEmergencySummary
import com.resq.emergency.data.NotificationConfirmIn
import com.resq.emergency.data.ResQApi
import com.resq.emergency.data.ResponderStatusUpdate
import com.resq.emergency.data.Route
import com.resq.emergency.data.RouteRequest
import com.resq.emergency.data.ServerClock
import com.resq.emergency.data.SessionStore
import com.resq.emergency.data.SosCreatorProgressOut
import com.resq.emergency.data.TokenRegistrationRequest
import com.resq.emergency.data.currentLocation
import com.resq.emergency.data.lastKnownLocation
import com.resq.emergency.data.sos.utcIso
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface NotificationDestination {
    data class NearbyEmergency(val sosId: String) : NotificationDestination
    data class CreatorSos(val sosId: String) : NotificationDestination
}

class CommunityRepository(
    private val context: Context,
    private val api: ResQApi,
    private val session: SessionStore,
) {
    val prefs = CommunityPreferences(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _availability = MutableStateFlow<AvailabilityOut?>(null)
    val availability = _availability.asStateFlow()

    private val _activeEmergencies = MutableStateFlow<List<NearbyEmergencySummary>>(emptyList())
    val activeEmergencies = _activeEmergencies.asStateFlow()

    private val _creatorProgressBySos = MutableStateFlow<Map<String, SosCreatorProgressOut>>(emptyMap())
    val creatorProgressBySos = _creatorProgressBySos.asStateFlow()

    private val _pendingDestination = MutableStateFlow<NotificationDestination?>(null)
    val pendingDestination = _pendingDestination.asStateFlow()

    private val notifiedInSession = mutableSetOf<String>()
    @Volatile
    private var activeUserId: String? = null

    fun bindUser(userId: String) {
        if (activeUserId != userId) {
            notifiedInSession.clear()
        }
        activeUserId = userId
    }

    fun onSignOut() {
        activeUserId = null
        notifiedInSession.clear()
        _availability.value = null
        _activeEmergencies.value = emptyList()
        _creatorProgressBySos.value = emptyMap()
    }

    fun openFromNotification(destination: NotificationDestination) {
        _pendingDestination.value = destination
    }

    fun consumePendingDestination() {
        _pendingDestination.value = null
    }

    fun isFirebaseConfigured(): Boolean = FcmTokenHelper.isFirebaseInitialized(context)

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasFineLocation(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun onNewPushToken(token: String) {
        prefs.saveToken(token)
        scope.launch {
            if (session.token() != null) {
                runCatching {
                    _availability.value = api.registerFcmToken(TokenRegistrationRequest(token))
                }
            }
        }
    }

    suspend fun confirmNotification(body: NotificationConfirmIn) {
        api.confirmCommunityNotification(body)
    }

    suspend fun registerPushTokenIfAvailable(): Result<String> {
        val tokenResult = FcmTokenHelper.fetchToken(context)
        tokenResult.onSuccess { token ->
            prefs.saveToken(token)
            if (session.token() != null) {
                _availability.value = api.registerFcmToken(TokenRegistrationRequest(token))
            }
        }
        return tokenResult
    }

    suspend fun updatePreferences(
        userId: String,
        alertsEnabled: Boolean,
        availableToAssist: Boolean,
    ): Result<AvailabilityOut> {
        val assist = if (alertsEnabled) availableToAssist else false
        prefs.saveSettings(userId, alertsEnabled, assist)
        return try {
            if (alertsEnabled) {
                val loc = resolveBatteryEfficientLocation()
                val req = AvailabilityUpdateRequest(
                    alertsEnabled = true,
                    availableToAssist = assist,
                    latitude = loc?.latitude,
                    longitude = loc?.longitude,
                    accuracyM = loc?.accuracy?.toDouble(),
                    locationCapturedAt = loc?.let { utcIso(ServerClock.normalizeForServer(it.time)) },
                )
                val out = api.updateCommunityAvailability(req)
                _availability.value = out
                registerPushTokenIfAvailable()
                refreshAvailability()
                Result.success(_availability.value ?: out)
            } else {
                val out = api.updateCommunityAvailability(
                    AvailabilityUpdateRequest(alertsEnabled = false, availableToAssist = false),
                )
                runCatching { api.revokeFcmToken() }.onSuccess { _availability.value = it }
                prefs.saveToken(null)
                _availability.value = _availability.value ?: out
                Result.success(_availability.value ?: out)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshAvailability(): AvailabilityOut? = runCatching {
        api.communityAvailability().also {
            _availability.value = it
            activeUserId?.let { uid -> prefs.saveSettings(uid, it.alertsEnabled, it.availableToAssist) }
        }
    }.getOrNull()

    suspend fun syncOnForeground() {
        val userId = activeUserId ?: return
        refreshAvailability()
        val alertsOn = _availability.value?.alertsEnabled ?: prefs.alertsEnabled(userId)
        val assistOn = _availability.value?.availableToAssist ?: prefs.availableToAssist(userId)
        if (alertsOn && hasLocationPermission()) {
            val loc = resolveBatteryEfficientLocation()
            if (loc != null) {
                runCatching {
                    _availability.value = api.updateCommunityAvailability(
                        AvailabilityUpdateRequest(
                            alertsEnabled = true,
                            availableToAssist = assistOn,
                            latitude = loc.latitude,
                            longitude = loc.longitude,
                            accuracyM = loc.accuracy.toDouble(),
                            locationCapturedAt = utcIso(ServerClock.normalizeForServer(loc.time)),
                        ),
                    )
                }
            }
            if (isFirebaseConfigured()) {
                runCatching { registerPushTokenIfAvailable() }
            }
        }
        refreshActiveEmergencies(notifyNew = alertsOn)
    }

    private suspend fun resolveBatteryEfficientLocation(): android.location.Location? {
        if (!hasLocationPermission()) return null
        val fine = hasFineLocation()
        val recent = lastKnownLocation(context, fine)
        if (recent != null && System.currentTimeMillis() - recent.time <= 120_000L) {
            return recent
        }
        return currentLocation(context, fine, timeoutMs = 4_000L) ?: recent
    }

    suspend fun refreshActiveEmergencies(notifyNew: Boolean = false): List<NearbyEmergencySummary> {
        val list = runCatching { api.myNearbyEmergencies() }.getOrElse { return _activeEmergencies.value }
        _activeEmergencies.value = list
        if (notifyNew) {
            list.forEach { item ->
                if (notifiedInSession.add(item.sosId)) {
                    EmergencyNotificationHelper.showNearbySosNotification(
                        context = context,
                        sosId = item.sosId,
                        distanceKm = item.distanceKm,
                    )
                    runCatching { confirmNotification(NotificationConfirmIn(sosId = item.sosId)) }
                }
            }
        }
        return list
    }

    suspend fun emergencyDetail(sosId: String): NearbyEmergencyDetail = api.nearbyEmergencyDetail(sosId)

    suspend fun acceptEmergency(sosId: String): NearbyEmergencyDetail =
        api.acceptNearbyEmergency(sosId).also { runCatching { refreshActiveEmergencies() } }

    suspend fun updateResponderStatus(sosId: String, status: String): NearbyEmergencyDetail =
        api.updateResponderStatus(sosId, ResponderStatusUpdate(status))
            .also { runCatching { refreshActiveEmergencies() } }

    suspend fun cancelAssistance(sosId: String): NearbyEmergencyDetail =
        api.cancelResponderAssistance(sosId).also { runCatching { refreshActiveEmergencies() } }

    suspend fun routeToEmergency(sosId: String): Route {
        if (!hasLocationPermission()) {
            throw IllegalStateException("Location permission is required to calculate a responder route.")
        }
        val fine = hasFineLocation()
        val loc = currentLocation(context, fine, timeoutMs = 6_000L)
            ?: lastKnownLocation(context, fine)
            ?: throw IllegalStateException("Current GPS location unavailable.")
        return api.routeToNearbyEmergency(sosId, RouteRequest(loc.latitude, loc.longitude, headcount = null))
    }

    suspend fun refreshCreatorProgress(sosId: String): SosCreatorProgressOut? = runCatching {
        api.sosCreatorProgress(sosId).also { prog ->
            _creatorProgressBySos.value = _creatorProgressBySos.value + (sosId to prog)
        }
    }.getOrNull()

    suspend fun resolveSos(sosId: String): SosCreatorProgressOut =
        api.resolveCommunitySos(sosId).also { prog ->
            _creatorProgressBySos.value = _creatorProgressBySos.value + (sosId to prog)
        }
}

