package com.resq.emergency.data.sos

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.ServiceState
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.resq.emergency.data.contacts.ContactPhoneValidator
import java.util.concurrent.ConcurrentHashMap

sealed interface SmsDispatchResult {
    data object Dispatched : SmsDispatchResult
    data class Failed(val reason: String) : SmsDispatchResult
}

data class SmsEnvironmentStatus(
    val canSendDirectly: Boolean,
    val reason: String? = null,
)

private data class PartProgress(
    var sentRemaining: Int,
    var deliverRemaining: Int,
    var sentFailed: Boolean = false,
)

/**
 * Direct SmsManager sender with permission, SIM, dual-SIM, cellular, and multipart handling.
 * Calls [onSent], [onDelivered], or [onFailed] strictly from Android carrier callbacks.
 */
class SosSmsSender(
    private val context: Context,
    private val onSent: (transmissionId: String) -> Unit,
    private val onDelivered: (transmissionId: String) -> Unit,
    private val onFailed: (transmissionId: String, reason: String) -> Unit,
) {
    private val inFlight = ConcurrentHashMap<String, PartProgress>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val id = intent?.getStringExtra(EXTRA_TRANSMISSION_ID) ?: return
            val progress = inFlight[id] ?: return
            when (intent.action) {
                ACTION_SMS_SENT -> {
                    val code = resultCode
                    if (code != Activity.RESULT_OK) {
                        progress.sentFailed = true
                        inFlight.remove(id)
                        onFailed(id, sentErrorMessage(code))
                        return
                    }
                    synchronized(progress) {
                        progress.sentRemaining -= 1
                        if (progress.sentRemaining <= 0 && !progress.sentFailed) {
                            onSent(id)
                            if (progress.deliverRemaining <= 0) inFlight.remove(id)
                        }
                    }
                }
                ACTION_SMS_DELIVERED -> {
                    if (resultCode == Activity.RESULT_OK) {
                        synchronized(progress) {
                            progress.deliverRemaining -= 1
                            if (progress.deliverRemaining <= 0 && !progress.sentFailed) {
                                inFlight.remove(id)
                                onDelivered(id)
                            }
                        }
                    }
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(ACTION_SMS_SENT)
            addAction(ACTION_SMS_DELIVERED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun checkEnvironment(): SmsEnvironmentStatus {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            return SmsEnvironmentStatus(false, "This device has no SMS telephony hardware.")
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return SmsEnvironmentStatus(false, "SMS permission not granted.")
        }
        val telephony = context.getSystemService(TelephonyManager::class.java)
            ?: return SmsEnvironmentStatus(false, "Telephony service unavailable.")
        val simState = telephony.simState
        if (simState == TelephonyManager.SIM_STATE_ABSENT) {
            return SmsEnvironmentStatus(false, "No SIM card detected.")
        }
        if (simState != TelephonyManager.SIM_STATE_READY) {
            return SmsEnvironmentStatus(false, "SIM card is not ready.")
        }
        val subId = resolveSubscriptionId()
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            // Check whether multi-SIM has no default SMS SIM selected.
            val simCount = if (Build.VERSION.SDK_INT >= 30) telephony.activeModemCount else 1
            if (simCount > 1) {
                return SmsEnvironmentStatus(false, "Select a default SMS SIM card in device settings.")
            }
        }
        val cellularUnavailable = runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                val state = telephony.serviceState?.state
                state == ServiceState.STATE_OUT_OF_SERVICE || state == ServiceState.STATE_POWER_OFF
            } else false
        }.getOrDefault(false)
        if (cellularUnavailable) {
            return SmsEnvironmentStatus(false, "Cellular network unavailable.")
        }
        return SmsEnvironmentStatus(true)
    }

    fun send(transmissionId: String, phoneNumber: String, message: String): SmsDispatchResult {
        if (!ContactPhoneValidator.isValid(phoneNumber)) {
            return SmsDispatchResult.Failed("Invalid phone number.")
        }
        val env = checkEnvironment()
        if (!env.canSendDirectly) {
            return SmsDispatchResult.Failed(env.reason ?: "SMS unavailable.")
        }
        val destination = ContactPhoneValidator.normalize(phoneNumber)
        return try {
            val smsManager = obtainSmsManager()
            val parts = smsManager.divideMessage(message)
            if (parts.isEmpty()) return SmsDispatchResult.Failed("Empty SMS message.")

            inFlight[transmissionId] = PartProgress(sentRemaining = parts.size, deliverRemaining = parts.size)

            if (parts.size == 1) {
                smsManager.sendTextMessage(
                    destination,
                    null,
                    parts[0],
                    pendingIntent(ACTION_SMS_SENT, transmissionId, 0),
                    pendingIntent(ACTION_SMS_DELIVERED, transmissionId, 1),
                )
            } else {
                val sentIntents = ArrayList<PendingIntent>(parts.size)
                val deliveryIntents = ArrayList<PendingIntent>(parts.size)
                for (index in parts.indices) {
                    sentIntents += pendingIntent(ACTION_SMS_SENT, transmissionId, index * 2)
                    deliveryIntents += pendingIntent(ACTION_SMS_DELIVERED, transmissionId, index * 2 + 1)
                }
                smsManager.sendMultipartTextMessage(destination, null, parts, sentIntents, deliveryIntents)
            }
            SmsDispatchResult.Dispatched
        } catch (_: SecurityException) {
            inFlight.remove(transmissionId)
            SmsDispatchResult.Failed("SMS permission denied.")
        } catch (e: Exception) {
            inFlight.remove(transmissionId)
            SmsDispatchResult.Failed(e.message ?: "Failed to queue SMS.")
        }
    }

    @SuppressLint("NewApi")
    @Suppress("DEPRECATION")
    private fun obtainSmsManager(): SmsManager {
        val subId = resolveSubscriptionId()
        return if (Build.VERSION.SDK_INT >= 31) {
            val base = context.getSystemService(SmsManager::class.java)
            if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) base.createForSubscriptionId(subId)
            else base
        } else {
            if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) SmsManager.getSmsManagerForSubscriptionId(subId)
            else SmsManager.getDefault()
        }
    }

    private fun resolveSubscriptionId(): Int {
        val smsDefault = SubscriptionManager.getDefaultSmsSubscriptionId()
        if (smsDefault != SubscriptionManager.INVALID_SUBSCRIPTION_ID) return smsDefault
        return SubscriptionManager.getDefaultSubscriptionId()
    }

    private fun pendingIntent(action: String, transmissionId: String, partOffset: Int): PendingIntent {
        val intent = Intent(action)
            .setPackage(context.packageName)
            .putExtra(EXTRA_TRANSMISSION_ID, transmissionId)
        val requestCode = (transmissionId.hashCode() * 31) + partOffset
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    private fun sentErrorMessage(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_NO_SERVICE -> "No cellular service."
        SmsManager.RESULT_ERROR_RADIO_OFF -> "Mobile radio is turned off (airplane mode)."
        SmsManager.RESULT_ERROR_NULL_PDU -> "Invalid SMS PDU."
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "SMS failed to send."
        else -> "SMS failed (code $code)."
    }

    companion object {
        private const val ACTION_SMS_SENT = "com.resq.emergency.SOS_SMS_SENT"
        private const val ACTION_SMS_DELIVERED = "com.resq.emergency.SOS_SMS_DELIVERED"
        private const val EXTRA_TRANSMISSION_ID = "transmission_id"
    }
}

