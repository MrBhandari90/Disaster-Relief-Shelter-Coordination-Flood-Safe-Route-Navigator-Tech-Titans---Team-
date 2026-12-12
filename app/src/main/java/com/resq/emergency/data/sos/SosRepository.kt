package com.resq.emergency.data.sos

import android.content.Context
import androidx.work.*
import com.resq.emergency.data.ResQApi
import com.resq.emergency.data.SosRequest
import com.resq.emergency.data.userMessage
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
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

enum class Outcome { RECEIVED, RETRY_LATER, STOP }

fun utcIso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

class SosRepository(private val context: Context, private val api: ResQApi, private val dao: SosDao) {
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

    /** Network-constrained retry with exponential backoff. Survives app restarts. */
    fun schedule() {
        val request = OneTimeWorkRequestBuilder<SosSendWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("sos-send", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Tries once now. Only a server response marks the alert as received. */
    suspend fun send(id: String): Outcome {
        val e = dao.get(id) ?: return Outcome.STOP
        if (e.delivery == Delivery.RECEIVED) return Outcome.RECEIVED
        return try {
            // Never send an alert under a different account than the one that created it.
            if (api.me().id != e.senderId) {
                dao.update(e.copy(lastError = "Saved under a different account. Sign in with that account to send it."))
                return Outcome.STOP
            }
            val receipt = api.sendSos(e.id, SosRequest(
                e.category, e.headcount, e.notes, e.latitude, e.longitude,
                e.accuracyM?.toDouble(), e.capturedAtMs?.let(::utcIso),
            ))
            dao.update(e.copy(delivery = Delivery.RECEIVED, serverId = receipt.id,
                rescueStatus = receipt.status, lastError = null, attempts = e.attempts + 1))
            Outcome.RECEIVED
        } catch (c: CancellationException) {
            throw c
        } catch (x: HttpException) {
            val permanent = x.code() in 400..499 && x.code() !in setOf(401, 408, 429)
            dao.update(e.copy(
                delivery = if (permanent) Delivery.FAILED else Delivery.PENDING,
                attempts = e.attempts + 1, lastError = x.userMessage()))
            if (permanent) Outcome.STOP else Outcome.RETRY_LATER
        } catch (x: IOException) {
            dao.update(e.copy(attempts = e.attempts + 1, lastError = x.userMessage()))
            Outcome.RETRY_LATER
        }
    }

    /** Manual retry. A refused (FAILED) alert is made pending again and re-sent. */
    suspend fun retry(id: String): Outcome {
        dao.get(id)?.takeIf { it.delivery == Delivery.FAILED }?.let { dao.update(it.copy(delivery = Delivery.PENDING)) }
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
        val repository = (applicationContext as com.resq.emergency.ResQApplication).sos
        return if (repository.sendAllPending()) Result.retry() else Result.success()
    }
}
