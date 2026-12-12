package com.resq.emergency.data.community

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.NotificationConfirmIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ResQMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        val app = applicationContext as? ResQApplication ?: return
        app.community.onNewPushToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val type = data["type"] ?: return
        val sosId = data["sos_id"] ?: return
        val app = applicationContext as? ResQApplication ?: return

        when (type) {
            "NEARBY_SOS" -> {
                val dist = data["distance_km"]?.toDoubleOrNull()
                EmergencyNotificationHelper.showNearbySosNotification(
                    context = applicationContext,
                    sosId = sosId,
                    distanceKm = dist,
                )
                val notifId = data["notification_id"]
                serviceScope.launch {
                    runCatching {
                        app.community.confirmNotification(NotificationConfirmIn(notifId, sosId))
                    }
                    app.community.refreshActiveEmergencies()
                }
            }
            "SOS_ASSISTANCE_UPDATE" -> {
                val status = data["lifecycle_status"] ?: return
                val count = data["responders_count"]?.toIntOrNull() ?: 0
                EmergencyNotificationHelper.showAssistanceUpdate(
                    context = applicationContext,
                    sosId = sosId,
                    lifecycleStatus = status,
                    respondersCount = count,
                )
                serviceScope.launch {
                    app.community.refreshCreatorProgress(sosId)
                }
            }
        }
    }
}

