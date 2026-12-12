package com.resq.emergency

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.data.community.EmergencyNotificationHelper
import com.resq.emergency.data.community.NotificationDestination
import com.resq.emergency.navigation.ResQRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent { ResQTheme { ResQRoot() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val app = applicationContext as? ResQApplication ?: return
        intent.getStringExtra(EmergencyNotificationHelper.EXTRA_NEARBY_SOS_ID)?.let { sosId ->
            app.community.openFromNotification(NotificationDestination.NearbyEmergency(sosId))
            intent.removeExtra(EmergencyNotificationHelper.EXTRA_NEARBY_SOS_ID)
            return
        }
        intent.getStringExtra(EmergencyNotificationHelper.EXTRA_CREATOR_SOS_ID)?.let { sosId ->
            app.community.openFromNotification(NotificationDestination.CreatorSos(sosId))
            intent.removeExtra(EmergencyNotificationHelper.EXTRA_CREATOR_SOS_ID)
        }
    }
}
