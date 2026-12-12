package com.resq.emergency.data.offline

import androidx.room.*
import com.resq.emergency.data.HazardRequest
import com.resq.emergency.data.ResQApi
import com.resq.emergency.data.ServerClock
import com.resq.emergency.data.SessionStore
import com.resq.emergency.data.sos.Delivery
import com.resq.emergency.data.sos.utcIso
import com.resq.emergency.data.userMessage
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

/** A citizen report waiting for the server. Never shown on the map or used for routing. */
@Entity(tableName = "pending_hazards")
data class PendingHazard(
    /** Also the Idempotency-Key. */
    @PrimaryKey val id: String,
    val ownerId: String,
    val category: String,
    val severity: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Int?,
    val observedAtMs: Long,
    val createdAtMs: Long,
    val delivery: String,
    val attempts: Int,
    val lastError: String?,
    val serverId: String?,
)

@Dao
interface PendingHazardDao {
    @Insert suspend fun insert(item: PendingHazard)
    @Update suspend fun update(item: PendingHazard)
    @Query("SELECT * FROM pending_hazards WHERE id = :id") suspend fun get(id: String): PendingHazard?
    @Query("SELECT * FROM pending_hazards WHERE ownerId = :owner ORDER BY createdAtMs DESC")
    fun observe(owner: String): Flow<List<PendingHazard>>
    @Query("SELECT * FROM pending_hazards WHERE delivery = 'PENDING' ORDER BY createdAtMs")
    suspend fun pending(): List<PendingHazard>
}

class HazardOutbox(
    private val api: ResQApi,
    private val session: SessionStore,
    private val dao: PendingHazardDao,
    private val schedule: () -> Unit,
) {
    private val lock = Mutex()

    fun observe(owner: String) = dao.observe(owner)

    /** Saved before any network use. */
    suspend fun enqueue(owner: String, request: HazardRequest, accuracyM: Int?, observedAtMs: Long): String {
        val id = UUID.randomUUID().toString()
        dao.insert(PendingHazard(
            id, owner, request.category, request.severity, request.description,
            request.latitude, request.longitude, accuracyM, observedAtMs,
            System.currentTimeMillis(), Delivery.PENDING, 0, null, null,
        ))
        schedule()
        return id
    }

    suspend fun send(id: String): Outcome = lock.withLock {
        val item = dao.get(id) ?: return Outcome.STOP
        if (item.delivery == Delivery.RECEIVED) return Outcome.RECEIVED
        if (item.delivery == Delivery.FAILED) return Outcome.STOP
        val token = session.token()
        val result = attempt(
            token, item.ownerId,
            accountOf = { api.meAs(it).id },
            send = {
                api.submitHazard(it, item.id, HazardRequest(
                    item.category, item.severity, item.description,
                    item.latitude, item.longitude, utcIso(ServerClock.normalizeForServer(item.observedAtMs)),
                ))
            },
            receiptId = { it.id },
            httpCode = { (it as? HttpException)?.code() },
        )
        dao.update(item.copy(
            delivery = when (result.outcome) {
                Outcome.RECEIVED -> Delivery.RECEIVED
                Outcome.STOP -> Delivery.FAILED
                else -> Delivery.PENDING
            },
            attempts = item.attempts + 1,
            serverId = result.receipt?.id,
            lastError = when {
                result.outcome == Outcome.RECEIVED -> null
                result.outcome == Outcome.PAUSED ->
                    if (token == null || result.error != null) SIGN_IN_MESSAGE else OTHER_ACCOUNT_MESSAGE
                else -> result.error?.userMessage() ?: "No valid answer from the server."
            },
        ))
        result.outcome
    }

    suspend fun retry(id: String) {
        lock.withLock {
            dao.get(id)?.takeIf { it.delivery == Delivery.FAILED }
                ?.let { dao.update(it.copy(delivery = Delivery.PENDING)) }
        }
        if (send(id) == Outcome.RETRY_LATER) schedule()
    }

    /** True if something should be retried later. */
    suspend fun sendAllPending(): Boolean {
        var again = false
        for (item in dao.pending()) if (send(item.id) == Outcome.RETRY_LATER) again = true
        return again
    }
}
