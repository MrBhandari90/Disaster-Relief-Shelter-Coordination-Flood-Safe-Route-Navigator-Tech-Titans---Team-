package com.resq.emergency.data

import android.content.Context
import com.resq.emergency.BuildConfig
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class BackendHealth(
    val connected: Boolean,
    val summary: String,
    val errorDetail: String? = null,
    val database: String? = null,
    val checkedAtMs: Long = 0L,
)

/**
 * Persists the runtime backend URL (Cloudflare Tunnel HTTPS or local Wi-Fi HTTP) so changing
 * Quick Tunnel URLs never requires rebuilding the APK.
 */
class ServerConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("resq_server_config", Context.MODE_PRIVATE)
    private val _baseUrl = MutableStateFlow(loadInitial())
    val baseUrl = _baseUrl.asStateFlow()
    private val registeredPools = CopyOnWriteArrayList<ConnectionPool>()

    private val probeClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    fun registerConnectionPool(pool: ConnectionPool) {
        if (pool !in registeredPools) registeredPools.add(pool)
    }

    private fun evictConnections() {
        probeClient.connectionPool.evictAll()
        registeredPools.forEach { it.evictAll() }
    }

    private fun loadInitial(): String {
        val saved = prefs.getString(KEY_BASE_URL, null)
        if (!saved.isNullOrBlank()) {
            val valid = ServerUrlValidator.normalize(saved, allowHttp = BuildConfig.DEBUG).getOrNull()
            if (valid != null) return valid
        }
        return BuildConfig.BASE_URL
    }

    fun currentBaseUrl(): String = _baseUrl.value

    fun defaultBaseUrl(): String = BuildConfig.BASE_URL

    fun save(rawUrl: String): Result<String> {
        val normalized = ServerUrlValidator.normalize(rawUrl, allowHttp = BuildConfig.DEBUG)
        normalized.onSuccess { url ->
            prefs.edit().putString(KEY_BASE_URL, url).apply()
            _baseUrl.value = url
            evictConnections()
        }
        return normalized
    }

    fun reset(): String {
        prefs.edit().remove(KEY_BASE_URL).apply()
        _baseUrl.value = BuildConfig.BASE_URL
        evictConnections()
        return BuildConfig.BASE_URL
    }

    suspend fun checkHealth(rawUrl: String = currentBaseUrl()): BackendHealth = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val normalized = ServerUrlValidator.normalize(rawUrl, allowHttp = BuildConfig.DEBUG).getOrElse { err ->
            val msg = err.message ?: "Invalid server URL."
            return@withContext BackendHealth(
                connected = false,
                summary = "Invalid server URL",
                errorDetail = msg,
                checkedAtMs = now,
            )
        }
        try {
            val request = Request.Builder()
                .url("${normalized}health")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            probeClient.newCall(request).execute().use { response ->
                ServerClock.recordServerTime(
                    response.header("X-ResQ-Server-Date"),
                    response.header("Date"),
                )
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = BackendErrorFormatter.formatHttpError(response.code, body)
                    return@withContext BackendHealth(
                        connected = false,
                        summary = "Backend unreachable (HTTP ${response.code})",
                        errorDetail = detail,
                        checkedAtMs = System.currentTimeMillis(),
                    )
                }
                val json = runCatching { JSONObject(body) }.getOrNull()
                val status = json?.optString("status").orEmpty().ifEmpty { "ok" }
                val db = json?.optString("database").orEmpty()
                if (status == "degraded" || db == "disconnected") {
                    return@withContext BackendHealth(
                        connected = false,
                        summary = "Backend database disconnected",
                        errorDetail = "Backend reachable, but database is disconnected.",
                        database = db.ifEmpty { null },
                        checkedAtMs = System.currentTimeMillis(),
                    )
                }
                val summary = if (db.isNotEmpty()) {
                    "Connected ($status · database: $db)"
                } else {
                    "Connected ($status)"
                }
                BackendHealth(
                    connected = true,
                    summary = summary,
                    errorDetail = null,
                    database = db.ifEmpty { null },
                    checkedAtMs = System.currentTimeMillis(),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val detail = BackendErrorFormatter.formatThrowable(e)
            BackendHealth(
                connected = false,
                summary = "Cannot reach ResQ backend",
                errorDetail = detail,
                checkedAtMs = System.currentTimeMillis(),
            )
        }
    }

    suspend fun testConnection(rawUrl: String): Result<String> {
        val health = checkHealth(rawUrl)
        return if (health.connected) {
            Result.success(health.summary)
        } else {
            Result.failure(IllegalStateException(health.errorDetail ?: health.summary))
        }
    }

    companion object {
        private const val KEY_BASE_URL = "base_url"
    }
}
