package com.resq.emergency.data.sos

object TransmissionChannel {
    const val SMS_HELPLINE = "SMS_HELPLINE"
    const val SMS_CONTACT = "SMS_CONTACT"
    const val SERVER = "SERVER"
}

object TransmissionStatus {
    const val PENDING = "PENDING"
    const val SENDING = "SENDING"
    const val SMS_SENT = "SMS_SENT"
    const val SMS_DELIVERED = "SMS_DELIVERED"
    const val SERVER_RECEIVED = "SERVER_RECEIVED"
    const val RESPONDER_ACKNOWLEDGED = "RESPONDER_ACKNOWLEDGED"
    const val FAILED = "FAILED"
}

/** Pure Kotlin SMS & server retry policy so JVM tests can verify bounded, duplicate-safe retries. */
object SosRetryPolicy {
    const val MAX_SMS_AUTO_ATTEMPTS = 3

    fun isTerminalSms(status: String): Boolean =
        status == TransmissionStatus.SMS_SENT || status == TransmissionStatus.SMS_DELIVERED

    /**
     * Only SMS records that have not yet been handed off to a carrier (PENDING or an
     * environmental pre-dispatch/radio-off/no-service failure) and remain below the retry cap
     * are eligible for automatic retry. Uncertain in-flight records (SENDING) are never
     * auto-retried so we do not duplicate emergency messages.
     */
    fun canAutoRetrySms(status: String, attempts: Int, lastError: String?): Boolean {
        if (attempts >= MAX_SMS_AUTO_ATTEMPTS) return false
        if (isTerminalSms(status)) return false
        if (status == TransmissionStatus.SENDING) return false
        if (status == TransmissionStatus.PENDING) return true
        if (status == TransmissionStatus.FAILED) {
            val msg = lastError.orEmpty()
            return msg.contains("No cellular service", ignoreCase = true) ||
                msg.contains("Cellular network unavailable", ignoreCase = true) ||
                msg.contains("Mobile radio is turned off", ignoreCase = true) ||
                msg.contains("SMS permission", ignoreCase = true) ||
                msg.contains("SIM card", ignoreCase = true)
        }
        return false
    }
}
