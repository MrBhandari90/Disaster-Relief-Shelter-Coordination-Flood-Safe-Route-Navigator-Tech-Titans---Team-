package com.resq.emergency.data.sos

import android.content.Context
import androidx.work.*
import com.resq.emergency.data.ResQApi
import com.resq.emergency.data.SessionStore
import com.resq.emergency.data.SosRequest
import com.resq.emergency.data.offline.*
import com.resq.emergency.data.userMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

data class SosDraft(
    val category: String,
    val headcount: Int,
    val notes: String?,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyM: Float?,
    val capturedAtMs: Long?,
)

fun utcIso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

class SosRepository(
    private val context: Context,
    private val api: ResQApi,
    private val session: SessionStore,
    private val dao: SosDao,
) {
    /** The worker and the screen may send at once; one at a time keeps states consistent. */
    private val lock = Mutex()

    fun observe(senderId: String) = dao.observe(senderId)

    /** Saves first, then schedules transmission. Returns the stored alert id. */
    suspend fun create(senderId: String, draft: SosDraft): String {
        val id = UUID.randomUUID().toString()
        dao.insert(SosEntity(
            id = id, senderId = senderId, category = draft.category, headcount = draft.headcount,
            notes = draft.notes, latitude = draft.latitude, longitude = draft.longitude,
            accuracyM = draft.accuracyM, capturedAtMs = draft.capturedAtMs,
            createdAtMs = System.currentTimeMillis(),
        ))
        schedule()
        return id
    }

    /**
     * Retry with exponential backoff that survives restarts. No network constraint on purpose:
     * Android's "connected" means internet-validated, which a laptop on a LAN is not.
     */
    fun schedule() {
        val request = OneTimeWorkRequestBuilder<SosSendWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("sos-send", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Tries once now. Only a server response marks the alert as received. */
    suspend fun send(id: String): Outcome = lock.withLock {
        val e = dao.get(id) ?: return Outcome.STOP
        if (e.delivery == Delivery.RECEIVED) return Outcome.RECEIVED
        if (e.delivery == Delivery.FAILED) return Outcome.STOP
        val token = session.token()
        val result = attempt(
            token, e.senderId,
            accountOf = { api.meAs(it).id },
            send = {
                api.sendSos(it, e.id, SosRequest(
                    e.category, e.headcount, e.notes, e.latitude, e.longitude,
                    e.accuracyM?.toDouble(), e.capturedAtMs?.let(::utcIso),
                ))
            },
            receiptId = { it.id },
            httpCode = { (it as? HttpException)?.code() },
        )
        dao.update(e.copy(
            delivery = when (result.outcome) {
                Outcome.RECEIVED -> Delivery.RECEIVED
                Outcome.STOP -> Delivery.FAILED
                else -> Delivery.PENDING
            },
            attempts = e.attempts + 1,
            serverId = result.receipt?.id,
            rescueStatus = result.receipt?.status,
            lastError = when {
                result.outcome == Outcome.RECEIVED -> null
                result.outcome == Outcome.PAUSED ->
                    if (token == null || result.error != null) SIGN_IN_MESSAGE else OTHER_ACCOUNT_MESSAGE
                else -> result.error?.userMessage() ?: "No valid answer from the server."
            },
        ))
        result.outcome
    }

    /** Manual retry. A refused (FAILED) alert is made pending again and re-sent. */
    suspend fun retry(id: String): Outcome {
        lock.withLock {
            dao.get(id)?.takeIf { it.delivery == Delivery.FAILED }
                ?.let { dao.update(it.copy(delivery = Delivery.PENDING)) }
        }
        val outcome = send(id)
        if (outcome == Outcome.RETRY_LATER) schedule()
        return outcome
    }

    suspend fun sendAllPending(): Boolean {
        var again = false
        for (e in dao.pending()) if (send(e.id) == Outcome.RETRY_LATER) again = true
        return again
    }

    /** Copies the server's rescue status onto alerts it has already received. */
    suspend fun refreshStatuses() {
        val remote = api.mySos().associateBy { it.id }
        for (e in dao.received()) {
            val status = remote[e.serverId]?.status ?: continue
            if (status != e.rescueStatus) dao.update(e.copy(rescueStatus = status))
        }
    }
}

class SosSendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Sends SOS first, then queued hazard reports.
        val app = applicationContext as com.resq.emergency.ResQApplication
        val sosAgain = app.sos.sendAllPending()
        val hazardsAgain = app.hazardOutbox.sendAllPending()
        return if (sosAgain || hazardsAgain) Result.retry() else Result.success()
    }
}
