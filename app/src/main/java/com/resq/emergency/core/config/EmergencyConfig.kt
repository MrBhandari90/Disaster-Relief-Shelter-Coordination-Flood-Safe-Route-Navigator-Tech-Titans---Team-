package com.resq.emergency.core.config

/**
 * Centralized emergency contact configuration.
 * The configured helpline is this project's demonstration helpline, not a verified
 * government emergency number. Official emergency number 112 remains separate.
 */
object EmergencyConfig {
    const val HELPLINE_NUMBER = "+91 9900139554"
    const val HELPLINE_NUMBER_RAW = "+919900139554"
    const val HELPLINE_LABEL = "ResQ Project Helpline (Demo)"
    const val OFFICIAL_EMERGENCY_NUMBER = "112"
}

