package com.resq.emergency

import android.app.Application
import androidx.room.Room
import com.resq.emergency.data.*
import com.resq.emergency.data.assistant.ChatHistory
import com.resq.emergency.data.assistant.MIGRATION_2_3
import com.resq.emergency.data.community.CommunityRepository
import com.resq.emergency.data.community.EmergencyNotificationHelper
import com.resq.emergency.data.contacts.ConnectedContactsRepository
import com.resq.emergency.data.contacts.MIGRATION_3_4
import com.resq.emergency.data.offline.*
import com.resq.emergency.data.sos.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ResQApplication : Application() {
    val session by lazy { SessionStore(this) }
    val serverConfig by lazy { ServerConfigStore(this) }
    private val _serverReachable = MutableStateFlow<Boolean?>(null)
    /** Result of the last request to the ResQ server; null before the first one. */
    val serverReachable = _serverReachable.asStateFlow()
    private val _backendHealth = MutableStateFlow<BackendHealth?>(null)
    val backendHealth = _backendHealth.asStateFlow()
    private val api by lazy {
        createApi(serverConfig, session) { reachable, detail ->
            _serverReachable.value = reachable
            if (!reachable) {
                _backendHealth.value = BackendHealth(
                    connected = false,
                    summary = "Cannot reach ResQ backend",
                    errorDetail = detail ?: "ResQ server unreachable.",
                    checkedAtMs = System.currentTimeMillis(),
                )
            } else if (_backendHealth.value?.connected != true) {
                _backendHealth.value = BackendHealth(
                    connected = true,
                    summary = "Connected to ResQ backend",
                    checkedAtMs = System.currentTimeMillis(),
                )
            }
        }
    }

    fun resetReachable() {
        _serverReachable.value = null
        _backendHealth.value = null
    }

    suspend fun checkBackendHealth(): BackendHealth {
        val result = serverConfig.checkHealth()
        _backendHealth.value = result
        _serverReachable.value = result.connected
        return result
    }
    private val db by lazy {
        Room.databaseBuilder(this, SosDatabase::class.java, "sos.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
    }
    private val cache by lazy { OfflineCache(db.cache()) }
    val routes by lazy { RouteRepository(api, cache) }
    val hazards by lazy { HazardRepository(api, cache) }
    val hazardStream by lazy { HazardWebSocketClient(serverConfig, session) }
    val safeZones by lazy { SafeZoneRepository(api, cache) }
    val blockedRoads by lazy { BlockedRoadRepository(api, cache) }
    val contacts by lazy { ConnectedContactsRepository(db.contacts()) }
    val sos by lazy { SosRepository(this, api, session, db.dao(), contacts) }
    val community by lazy { CommunityRepository(this, api, session) }
    val hazardOutbox by lazy { HazardOutbox(api, session, db.hazards()) { sos.schedule() } }
    val chat by lazy { ChatHistory(db.chat()) }
    val auth by lazy { AuthRepository(api, session, cache) }
    val shelters by lazy { ShelterRepository(api, cache, filesDir.resolve("shelters.json")) }

    suspend fun fetchAdminSos(limit: Int = 50): List<AdminSosItem> = api.adminSosList(limit = limit).items

    override fun onCreate() {
        super.onCreate()
        EmergencyNotificationHelper.ensureChannels(this)
    }

    /** Foreground catch-up: verify /health, send what is queued, then refresh caches. */
    suspend fun sync() {
        val steps = listOf<suspend () -> Unit>(
            { checkBackendHealth() },
            { sos.retryEligibleSms() },
            { sos.sendAllPending() },
            { hazardOutbox.sendAllPending() },
            { shelters.refreshAll() },
            { hazards.refreshVerified() },
            { safeZones.refreshAll() },
            { blockedRoads.refreshAll() },
            { sos.refreshStatuses() },
            { community.syncOnForeground() },
        )
        for (step in steps) {
            try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next run tries again.
            }
        }
    }
}
