package com.resq.emergency.data.community

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.resq.emergency.MainActivity
import com.resq.emergency.R
import java.util.Locale
import kotlin.math.abs

object EmergencyNotificationHelper {
    const val CHANNEL_ID = "resq_nearby_emergency_alerts"
    const val CHANNEL_NAME = "Nearby Emergency Alerts"
    const val UPDATES_CHANNEL_ID = "resq_sos_updates"
    const val UPDATES_CHANNEL_NAME = "SOS Status Updates"
    const val EXTRA_NEARBY_SOS_ID = "resq_nearby_sos_id"
    const val EXTRA_CREATOR_SOS_ID = "resq_creator_sos_id"
    const val EXTRA_DISMISS_ID = "resq_dismiss_notif_id"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val nearbyChannel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "High-priority alerts when a nearby ResQ user activates SOS."
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350)
            setSound(soundUri, audioAttrs)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }

        val updatesChannel = NotificationChannel(
            UPDATES_CHANNEL_ID,
            UPDATES_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Updates when a nearby responder offers assistance for your SOS."
            enableVibration(true)
        }

        manager.createNotificationChannel(nearbyChannel)
        manager.createNotificationChannel(updatesChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Lock-screen safe alert: never includes exact coordinates, victim name, phone, or notes.
     */
    fun showNearbySosNotification(
        context: Context,
        sosId: String,
        distanceKm: Double?,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = ("nearby:$sosId").hashCode().let { if (it == 0) 1001 else abs(it) }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NEARBY_SOS_ID, sosId)
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, EmergencyNotificationReceiver::class.java).apply {
            putExtra(EXTRA_DISMISS_ID, notifId)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val distSuffix = distanceKm?.let { String.format(Locale.US, " (~%.1f km away)", it) }.orEmpty()
        val body = "A person near your location has requested emergency assistance.$distSuffix"

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Emergency SOS Nearby")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "View Emergency", openPending)
            .addAction(0, "Dismiss", dismissPending)
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(notifId, notification) }
    }

    fun showAssistanceUpdate(
        context: Context,
        sosId: String,
        lifecycleStatus: String,
        respondersCount: Int,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = ("update:$sosId").hashCode().let { if (it == 0) 2001 else abs(it) }
        val message = when (lifecycleStatus) {
            "ASSISTANCE_OFFERED" ->
                if (respondersCount > 1) "$respondersCount nearby users have offered assistance."
                else "A nearby user has offered assistance."
            "RESPONDER_EN_ROUTE" -> "Your responder is on the way."
            "RESPONDER_ARRIVED" -> "A responder has arrived near your location."
            "ASSISTANCE_CANCELLED" -> "Community assistance was cancelled."
            "EMERGENCY_RESOLVED" -> "Your SOS alert was marked resolved."
            else -> return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CREATOR_SOS_ID, sosId)
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, UPDATES_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("ResQ SOS Update")
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(notifId, notification) }
    }
}

class EmergencyNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EmergencyNotificationHelper.EXTRA_DISMISS_ID, -1)
        if (id != -1) {
            NotificationManagerCompat.from(context).cancel(id)
        }
    }
}

