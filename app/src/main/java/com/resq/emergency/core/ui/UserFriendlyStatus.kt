package com.resq.emergency.core.ui

import com.resq.emergency.BuildConfig
import com.resq.emergency.data.BackendHealth
import com.resq.emergency.data.User
import com.resq.emergency.data.llm.ModelStatus
import com.resq.emergency.data.sos.Delivery

data class UiConnectionState(
    val tone: StatusTone,
    val badge: String,
    val title: String,
    val detail: String,
)

data class CleanedAssistantText(
    val body: String,
    val isAiGenerated: Boolean = false,
    val isFallback: Boolean = false,
)

/**
 * Converts technical network, model, and role strings into plain citizen-facing labels.
 * Developer-only details stay isolated inside Developer Settings.
 */
object UserFriendlyStatus {
    fun isDeveloperAuthorized(user: User?): Boolean =
        BuildConfig.DEBUG || user?.role.equals("ADMIN", ignoreCase = true)

    fun friendlyRole(role: String): String = when (role.uppercase()) {
        "ADMIN" -> "Administrator"
        "RESPONDER" -> "Emergency Responder"
        else -> "Registered Citizen"
    }

    fun connectionState(online: Boolean?, health: BackendHealth?): UiConnectionState = when {
        health?.connected == true -> UiConnectionState(
            tone = StatusTone.SAFE,
            badge = "Online",
            title = "Connected",
            detail = "Live shelter, hazard, and SOS services are active.",
        )
        online == false -> UiConnectionState(
            tone = StatusTone.NEUTRAL,
            badge = "Offline",
            title = "No internet connection",
            detail = "Emergency contacts, SMS SOS, offline assistant, and saved shelters remain available.",
        )
        health?.connected == false -> UiConnectionState(
            tone = StatusTone.WARNING,
            badge = "Offline",
            title = "Unable to connect",
            detail = "ResQ services are temporarily unreachable. Saved data and offline SOS/AI remain ready.",
        )
        else -> UiConnectionState(
            tone = StatusTone.INFO,
            badge = "Checking",
            title = "Checking connection",
            detail = "Verifying connection to emergency services.",
        )
    }

    fun bannerMessage(reachable: Boolean?, online: Boolean, waiting: Int, failed: Int): String =
        listOfNotNull(
            when {
                !online -> "Offline. Saved data remains available."
                reachable == false -> "Unable to connect to live updates. Offline features remain ready."
                else -> null
            },
            if (waiting > 0) "$waiting saved. Waiting for connection." else null,
            if (failed > 0) "$failed could not be delivered. Review in SOS or Report." else null,
        ).joinToString(" · ")

    fun assistantStatusLabel(status: ModelStatus): String = when (status) {
        ModelStatus.LOADING -> "Starting offline mode…"
        ModelStatus.READY -> "Available offline"
        ModelStatus.GENERATING -> "Preparing response…"
        ModelStatus.UNAVAILABLE -> "Emergency guide ready"
    }

    fun cleanAssistantMessage(raw: String): CleanedAssistantText {
        if (raw.startsWith("AI-generated (may be wrong)\n\n")) {
            return CleanedAssistantText(
                body = raw.removePrefix("AI-generated (may be wrong)\n\n").trim(),
                isAiGenerated = true,
            )
        }
        if (raw.startsWith("EMERGENCY FALLBACK (not AI).")) {
            val parts = raw.split("\n\n", limit = 2)
            return CleanedAssistantText(
                body = (parts.getOrNull(1) ?: raw).trim(),
                isFallback = true,
            )
        }
        return CleanedAssistantText(body = raw.trim())
    }

    fun friendlySyncLabel(delivery: String): String = when (delivery) {
        Delivery.RECEIVED -> "Request received by server"
        Delivery.FAILED -> "Unable to send"
        else -> "Saved. Waiting for connection."
    }
}

