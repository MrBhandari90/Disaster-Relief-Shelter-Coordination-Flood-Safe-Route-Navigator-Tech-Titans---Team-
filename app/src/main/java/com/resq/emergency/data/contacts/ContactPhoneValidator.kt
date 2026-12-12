package com.resq.emergency.data.contacts

import java.util.Locale

/** Pure Kotlin phone normalization and validation so JVM tests can verify it directly. */
object ContactPhoneValidator {
    private val STRIP_REGEX = Regex("[\\s().-]+")
    private val VALID_INTL = Regex("^\\+[1-9]\\d{6,14}$")
    private val VALID_LOCAL = Regex("^\\d{7,15}$")

    /** Removes formatting characters while keeping a leading '+' or converting '00' prefix. */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasPlus = trimmed.startsWith("+")
        val cleaned = trimmed.replace(STRIP_REGEX, "")
        val digitsOnly = cleaned.filter { it.isDigit() }
        return when {
            hasPlus -> "+$digitsOnly"
            cleaned.startsWith("00") && digitsOnly.length > 4 -> "+${digitsOnly.drop(2)}"
            else -> digitsOnly
        }
    }

    fun isValid(raw: String): Boolean {
        val norm = normalize(raw)
        return VALID_INTL.matches(norm) || VALID_LOCAL.matches(norm)
    }

    /**
     * Canonical comparison key to prevent duplicates across formatted variants
     * (e.g., "+91 99001-39554", "+919900139554", "09900139554", "9900139554").
     */
    fun duplicateKey(raw: String): String {
        val norm = normalize(raw)
        if (norm.isEmpty()) return ""
        val digits = norm.filter { it.isDigit() }
        // Normalize 10-digit Indian local numbers and 0-prefixed Indian numbers to +91 form for dedup.
        return when {
            norm.startsWith("+") -> "+$digits"
            digits.length == 11 && digits.startsWith("0") -> "+91${digits.drop(1)}"
            digits.length == 10 && digits.first() in '6'..'9' -> "+91$digits"
            else -> digits
        }.lowercase(Locale.US)
    }
}

