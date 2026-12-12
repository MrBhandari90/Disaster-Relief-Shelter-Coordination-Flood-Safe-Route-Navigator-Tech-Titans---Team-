package com.resq.emergency.data.community

import android.content.Context

class CommunityPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("resq_community_prefs", Context.MODE_PRIVATE)

    fun alertsEnabled(userId: String): Boolean = prefs.getBoolean("${userId}_alerts", false)
    fun availableToAssist(userId: String): Boolean = prefs.getBoolean("${userId}_assist", false)

    fun saveSettings(userId: String, alerts: Boolean, assist: Boolean) {
        prefs.edit()
            .putBoolean("${userId}_alerts", alerts)
            .putBoolean("${userId}_assist", assist)
            .apply()
    }

    fun savedToken(): String? = prefs.getString("fcm_token", null)
    fun saveToken(token: String?) {
        if (token.isNullOrBlank()) prefs.edit().remove("fcm_token").apply()
        else prefs.edit().putString("fcm_token", token).apply()
    }
}

