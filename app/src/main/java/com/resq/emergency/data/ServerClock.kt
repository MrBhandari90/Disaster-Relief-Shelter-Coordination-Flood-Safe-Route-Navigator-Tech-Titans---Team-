package com.resq.emergency.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Tracks clock skew between this device and the ResQ server via standard HTTP Date headers
 * so location timestamps sent from phones with misconfigured clocks/timezones remain accurate
 * relative to server UTC without altering local Room/UI timestamps.
 */
object ServerClock {
    @Volatile
    private var offsetMs: Long = 0L

    @Volatile
    private var calibrated: Boolean = false

    fun recordServerTime(
        serverEpochHeader: String?,
        dateHeader: String?,
        deviceNowMs: Long = System.currentTimeMillis(),
    ) {
        val epochMs = serverEpochHeader?.trim()?.toLongOrNull()
        if (epochMs != null && epochMs > 0L) {
            offsetMs = epochMs - deviceNowMs
            calibrated = true
            return
        }
        recordServerDateHeader(dateHeader, deviceNowMs)
    }

    fun recordServerDateHeader(dateHeader: String?, deviceNowMs: Long = System.currentTimeMillis()) {
        if (dateHeader.isNullOrBlank()) return
        val parsed = parseHttpDate(dateHeader) ?: return
        offsetMs = parsed - deviceNowMs
        calibrated = true
    }

    /** Test-friendly helper. */
    fun setOffsetForTest(offsetMillis: Long, isCalibrated: Boolean = true) {
        offsetMs = offsetMillis
        calibrated = isCalibrated
    }

    fun hasLargeSkew(): Boolean = calibrated && abs(offsetMs) > 60_000L

    fun normalizeForServer(
        capturedDeviceMs: Long,
        deviceNowMs: Long = System.currentTimeMillis(),
    ): Long {
        if (!calibrated) return capturedDeviceMs
        val serverNow = deviceNowMs + offsetMs
        val lower = serverNow - 24L * 3600_000L
        val upper = serverNow + 60_000L
        if (capturedDeviceMs in lower..upper) {
            return minOf(capturedDeviceMs, serverNow)
        }
        val ageMs = (deviceNowMs - capturedDeviceMs).coerceAtLeast(0L)
        return serverNow - ageMs
    }

    private fun parseHttpDate(value: String): Long? {
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy",
        )
        for (pattern in patterns) {
            val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val parsed = runCatching { fmt.parse(value.trim())?.time }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}

