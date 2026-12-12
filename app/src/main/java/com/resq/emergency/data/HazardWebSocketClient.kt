package com.resq.emergency.data

import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

enum class WsStreamState {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
}

data class HazardRealtimeEvent(
    val eventType: String,
    val hazardId: String? = null,
    val hazardStatus: String? = null,
    val category: String? = null,
    val severity: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val segmentIds: List<String> = emptyList(),
    val revision: String? = null,
    val updatedAt: String? = null,
)

/**
 * Authenticated WebSocket stream for real-time hazard confirmations and resolutions.
 * Isolated from global health signals: temporary disconnects fall back to REST polling
 * without marking the rest of the ResQ app offline.
 */
class HazardWebSocketClient(
    private val serverConfig: ServerConfigStore,
    private val session: SessionStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }

    private val _events = MutableSharedFlow<HazardRealtimeEvent>(extraBufferCapacity = 32)
    val events = _events.asSharedFlow()

    private val _connectionState = MutableStateFlow(WsStreamState.IDLE)
    val connectionState = _connectionState.asStateFlow()

    private var loopJob: Job? = null
    private var activeSocket: WebSocket? = null

    fun start() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            var backoffMs = 1_000L
            while (isActive) {
                val token = session.token()
                if (token.isNullOrBlank()) {
                    _connectionState.value = WsStreamState.IDLE
                    delay(3_000L)
                    continue
                }
                val wsUrl = buildWsUrl(serverConfig.currentBaseUrl(), token)
                if (wsUrl == null) {
                    _connectionState.value = WsStreamState.RECONNECTING
                    delay(5_000L)
                    continue
                }

                _connectionState.value =
                    if (backoffMs == 1_000L) WsStreamState.CONNECTING else WsStreamState.RECONNECTING

                val closedSignal = kotlinx.coroutines.CompletableDeferred<Boolean>()
                var connectedOnce = false

                val request = Request.Builder().url(wsUrl).build()
                val socket = client.newWebSocket(
                    request,
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            connectedOnce = true
                            backoffMs = 1_000L
                            _connectionState.value = WsStreamState.CONNECTED
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            parseEvent(text)?.let { ev -> _events.tryEmit(ev) }
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            closedSignal.complete(connectedOnce)
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            closedSignal.complete(false)
                        }
                    },
                )
                activeSocket = socket
                try {
                    closedSignal.await()
                } catch (e: CancellationException) {
                    socket.close(1000, "Map stopped")
                    throw e
                } finally {
                    activeSocket = null
                }
                if (!isActive) break
                _connectionState.value = WsStreamState.RECONNECTING
                delay(backoffMs)
                backoffMs = min(backoffMs * 2L, 30_000L)
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        activeSocket?.close(1000, "Stopped")
        activeSocket = null
        _connectionState.value = WsStreamState.IDLE
    }

    private fun buildWsUrl(baseUrl: String, token: String): String? {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val wsBase = when {
            trimmed.startsWith("https://", ignoreCase = true) -> "wss://" + trimmed.removePrefix("https://")
            trimmed.startsWith("http://", ignoreCase = true) -> "ws://" + trimmed.removePrefix("http://")
            else -> return null
        }
        val encoded = URLEncoder.encode(token, "UTF-8")
        return "$wsBase/api/v1/hazards/ws?token=$encoded"
    }

    private fun parseEvent(raw: String): HazardRealtimeEvent? = runCatching {
        val obj = JSONObject(raw)
        val type = obj.optString("event_type")
        if (type.isBlank() || type == "PONG") return@runCatching null
        val segArray = obj.optJSONArray("segment_ids")
        val segments = buildList {
            if (segArray != null) {
                for (i in 0 until segArray.length()) {
                    segArray.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        HazardRealtimeEvent(
            eventType = type,
            hazardId = obj.optString("hazard_id").ifBlank { null },
            hazardStatus = obj.optString("hazard_status").ifBlank { null },
            category = obj.optString("category").ifBlank { null },
            severity = obj.optString("severity").ifBlank { null },
            latitude = if (obj.has("latitude") && !obj.isNull("latitude")) obj.optDouble("latitude") else null,
            longitude = if (obj.has("longitude") && !obj.isNull("longitude")) obj.optDouble("longitude") else null,
            segmentIds = segments,
            revision = obj.optString("revision").ifBlank { null },
            updatedAt = obj.optString("updated_at").ifBlank { null },
        )
    }.getOrNull()
}

