package com.resq.emergency.data.sos

import android.content.Context
import androidx.work.*
import com.resq.emergency.core.config.EmergencyConfig
import com.resq.emergency.data.ResQApi
import com.resq.emergency.data.ServerClock
import com.resq.emergency.data.SessionStore
import com.resq.emergency.data.SosRequest
import com.resq.emergency.data.contacts.ConnectedContactsRepository
import com.resq.emergency.data.offline.*
import com.resq.emergency.data.userMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
    val locationIsLastKnown: Boolean = false,
)

fun utcIso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

class SosRepository(
    private val context: Context,
    private val api: ResQApi,
    private val session: SessionStore,
    private val dao: SosDao,
    private val contacts: ConnectedContactsRepository,
) {
    /** The worker and the screen may send at once; one at a time keeps states consistent. */
    private val lock = Mutex()
    private val smsLock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val smsSender = SosSmsSender(
        context = context,
        onSent = { txId ->
            scope.launch {
                smsLock.withLock {
                    val tx = dao.getTransmission(txId) ?: return@withLock
                    if (tx.status != TransmissionStatus.SMS_DELIVERED) {
                        dao.updateTransmission(
                            tx.copy(
                                status = TransmissionStatus.SMS_SENT,
                                lastError = null,
                                updatedAtMs = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
            }
        },
        onDelivered = { txId ->
            scope.launch {
                smsLock.withLock {
                    val tx = dao.getTransmission(txId) ?: return@withLock
                    dao.updateTransmission(
                        tx.copy(
                            status = TransmissionStatus.SMS_DELIVERED,
                            lastError = null,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        },
        onFailed = { txId, reason ->
            scope.launch {
                smsLock.withLock {
                    val tx = dao.getTransmission(txId) ?: return@withLock
                    if (!SosRetryPolicy.isTerminalSms(tx.status)) {
                        dao.updateTransmission(
                            tx.copy(
                                status = TransmissionStatus.FAILED,
                                lastError = reason,
                                updatedAtMs = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
            }
        },
    )

    fun observe(senderId: String) = dao.observe(senderId)

    fun observeTransmissions(senderId: String) = dao.observeTransmissions(senderId)

    fun smsEnvironment(): SmsEnvironmentStatus = smsSender.checkEnvironment()

    fun formattedMessage(sos: SosEntity): String = SosMessageFormatter.format(
        userName = sos.userName,
        description = sos.notes,
        latitude = sos.latitude,
        longitude = sos.longitude,
        capturedAtMs = sos.capturedAtMs,
        isLastKnown = sos.locationIsLastKnown,
        sosId = sos.id,
    )

    /** Saves SOS and per-recipient transmission records first, then schedules server sync. */
    suspend fun create(senderId: String, userName: String, draft: SosDraft): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        dao.insert(
            SosEntity(
                id = id,
                senderId = senderId,
                userName = userName,
                category = draft.category,
                headcount = draft.headcount,
                notes = draft.notes,
                latitude = draft.latitude,
                longitude = draft.longitude,
                accuracyM = draft.accuracyM,
                capturedAtMs = draft.capturedAtMs,
                locationIsLastKnown = draft.locationIsLastKnown,
                createdAtMs = now,
            ),
        )
        val personal = contacts.list(senderId).map { it.name to it.phoneNumber }
        val recipients = SosMessageFormatter.buildRecipients(
            helplineName = EmergencyConfig.HELPLINE_LABEL,
            helplineNumber = EmergencyConfig.HELPLINE_NUMBER_RAW,
            personalContacts = personal,
        )
        val transmissions = recipients.map { r ->
            SosTransmissionEntity(
                id = UUID.randomUUID().toString(),
                sosId = id,
                channel = r.channel,
                recipientName = r.name,
                recipientPhone = r.phoneNumber,
                status = TransmissionStatus.PENDING,
                updatedAtMs = now,
            )
        } + SosTransmissionEntity(
            id = UUID.randomUUID().toString(),
            sosId = id,
            channel = TransmissionChannel.SERVER,
            recipientName = "ResQ Server",
            recipientPhone = null,
            status = TransmissionStatus.PENDING,
            updatedAtMs = now,
        )
        dao.insertTransmissions(transmissions)
        schedule()
        return id
    }

    /** Sends SMS independently of internet connectivity for all pending SMS recipients of [sosId]. */
    suspend fun dispatchSmsForSos(sosId: String) {
        val sos = dao.get(sosId) ?: return
        val message = formattedMessage(sos)
        val items = dao.transmissionsForSos(sosId)
            .filter { it.channel == TransmissionChannel.SMS_HELPLINE || it.channel == TransmissionChannel.SMS_CONTACT }
        for (tx in items) {
            if (tx.status == TransmissionStatus.PENDING) {
                dispatchSmsTransmission(sos, tx, message)
            }
        }
    }

    private suspend fun dispatchSmsTransmission(sos: SosEntity, current: SosTransmissionEntity, message: String) {
        val phone = current.recipientPhone ?: return
        smsLock.withLock {
            val latest = dao.getTransmission(current.id) ?: return@withLock
            if (SosRetryPolicy.isTerminalSms(latest.status) || latest.status == TransmissionStatus.SENDING) {
                return@withLock
            }
            val env = smsSender.checkEnvironment()
            val now = System.currentTimeMillis()
            if (!env.canSendDirectly) {
                val reason = env.reason ?: "SMS unavailable."
                val keepPending = reason.contains("Cellular network unavailable", ignoreCase = true)
                dao.updateTransmission(
                    latest.copy(
                        status = if (keepPending) TransmissionStatus.PENDING else TransmissionStatus.FAILED,
                        lastError = reason,
                        updatedAtMs = now,
                    ),
                )
                return@withLock
            }
            dao.updateTransmission(
                latest.copy(
                    status = TransmissionStatus.SENDING,
                    attempts = latest.attempts + 1,
                    lastError = null,
                    updatedAtMs = now,
                ),
            )
            when (val res = smsSender.send(latest.id, phone, message)) {
                SmsDispatchResult.Dispatched -> Unit
                is SmsDispatchResult.Failed -> {
                    dao.updateTransmission(
                        latest.copy(
                            status = TransmissionStatus.FAILED,
                            attempts = latest.attempts + 1,
                            lastError = res.reason,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }
    }

    /** Retries eligible queued SMS records once cellular/permission becomes available (bounded). */
    suspend fun retryEligibleSms() {
        if (!smsSender.checkEnvironment().canSendDirectly) return
        val candidates = dao.smsRetryCandidates()
        for (tx in candidates) {
            if (!SosRetryPolicy.canAutoRetrySms(tx.status, tx.attempts, tx.lastError)) continue
            val sos = dao.get(tx.sosId) ?: continue
            dispatchSmsTransmission(sos, tx, formattedMessage(sos))
        }
    }

    /** Manual retry for a single transmission record (SMS or Server). */
    suspend fun retryTransmission(transmissionId: String) {
        val tx = dao.getTransmission(transmissionId) ?: return
        if (tx.channel == TransmissionChannel.SERVER) {
            retry(tx.sosId)
            return
        }
        if (SosRetryPolicy.isTerminalSms(tx.status)) return
        val sos = dao.get(tx.sosId) ?: return
        if (tx.status == TransmissionStatus.SENDING) {
            // Manual user retry resets uncertain SENDING state so the user explicitly controls resend.
            smsLock.withLock {
                dao.getTransmission(tx.id)?.let {
                    dao.updateTransmission(it.copy(status = TransmissionStatus.PENDING, updatedAtMs = System.currentTimeMillis()))
                }
            }
        }
        dispatchSmsTransmission(sos, tx, formattedMessage(sos))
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

        val serverTx = dao.serverTransmission(id)
        if (serverTx != null) {
            dao.updateTransmission(
                serverTx.copy(
                    status = TransmissionStatus.SENDING,
                    attempts = serverTx.attempts + 1,
                    lastError = null,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }

        val token = session.token()
        val result = attempt(
            token, e.senderId,
            accountOf = { api.meAs(it).id },
            send = {
                api.sendSos(
                    it,
                    e.id,
                    SosRequest(
                        category = e.category,
                        headcount = e.headcount,
                        notes = e.notes,
                        latitude = e.latitude,
                        longitude = e.longitude,
                        accuracyM = e.accuracyM?.toDouble(),
                        locationCapturedAt = e.capturedAtMs?.let { utcIso(ServerClock.normalizeForServer(it)) },
                        locationIsLastKnown = e.locationIsLastKnown,
                        clientCreatedAt = utcIso(ServerClock.normalizeForServer(e.createdAtMs)),
                    ),
                )
            },
            receiptId = { it.id },
            httpCode = { (it as? HttpException)?.code() },
        )
        val errMsg = when {
            result.outcome == Outcome.RECEIVED -> null
            result.outcome == Outcome.PAUSED ->
                if (token == null || result.error != null) SIGN_IN_MESSAGE else OTHER_ACCOUNT_MESSAGE
            else -> result.error?.userMessage() ?: "No valid answer from the server."
        }
        dao.update(
            e.copy(
                delivery = when (result.outcome) {
                    Outcome.RECEIVED -> Delivery.RECEIVED
                    Outcome.STOP -> Delivery.FAILED
                    else -> Delivery.PENDING
                },
                attempts = e.attempts + 1,
                serverId = result.receipt?.id,
                rescueStatus = result.receipt?.status,
                lastError = errMsg,
            ),
        )
        if (serverTx != null) {
            val serverStatus = when (result.outcome) {
                Outcome.RECEIVED -> {
                    val remote = result.receipt?.status
                    if (remote == "ACKNOWLEDGED" || remote == "RESOLVED") TransmissionStatus.RESPONDER_ACKNOWLEDGED
                    else TransmissionStatus.SERVER_RECEIVED
                }
                Outcome.STOP -> TransmissionStatus.FAILED
                else -> TransmissionStatus.PENDING
            }
            dao.updateTransmission(
                serverTx.copy(
                    status = serverStatus,
                    attempts = serverTx.attempts + 1,
                    lastError = errMsg,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }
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
        if (ServerClock.hasLargeSkew()) {
            lock.withLock {
                for (failed in dao.clockSkewFailed()) {
                    dao.update(failed.copy(delivery = Delivery.PENDING))
                }
            }
        }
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
            if (status == "ACKNOWLEDGED" || status == "RESOLVED") {
                val tx = dao.serverTransmission(e.id)
                if (tx != null && tx.status != TransmissionStatus.RESPONDER_ACKNOWLEDGED) {
                    dao.updateTransmission(
                        tx.copy(
                            status = TransmissionStatus.RESPONDER_ACKNOWLEDGED,
                            lastError = null,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }
    }
}

class SosSendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Sends SOS first, then queued hazard reports, and checks eligible SMS retries.
        val app = applicationContext as com.resq.emergency.ResQApplication
        app.sos.retryEligibleSms()
        val sosAgain = app.sos.sendAllPending()
        val hazardsAgain = app.hazardOutbox.sendAllPending()
        return if (sosAgain || hazardsAgain) Result.retry() else Result.success()
    }
}
