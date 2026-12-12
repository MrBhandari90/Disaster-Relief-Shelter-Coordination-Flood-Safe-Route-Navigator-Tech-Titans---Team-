package com.resq.emergency.data.sos

import com.resq.emergency.data.contacts.ContactPhoneValidator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SosSmsRecipient(
    val channel: String,
    val name: String,
    val phoneNumber: String,
)

/**
 * Pure Kotlin SOS SMS formatter & recipient deduplicator so JVM checks can verify every rule.
 */
object SosMessageFormatter {
    fun formatTimestampUtc(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(ms))

    fun googleMapsUrl(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", latitude, longitude)

    fun format(
        userName: String,
        description: String?,
        latitude: Double?,
        longitude: Double?,
        capturedAtMs: Long?,
        isLastKnown: Boolean,
        sosId: String,
    ): String = buildList {
        add("RESQ EMERGENCY SOS")
        add("")
        add("I need immediate assistance.")
        add("")
        add("Name: ${userName.trim().ifEmpty { "ResQ User" }}")
        val cleanDesc = description?.trim().orEmpty()
        if (cleanDesc.isNotEmpty()) {
            add("")
            add("Situation: $cleanDesc")
        }
        add("")
        if (latitude != null && longitude != null) {
            val coords = String.format(Locale.US, "%.6f, %.6f", latitude, longitude)
            if (isLastKnown) {
                add("Location (last known): $coords")
            } else {
                add("Location: $coords")
            }
            add("Map: ${googleMapsUrl(latitude, longitude)}")
            val ts = capturedAtMs?.let(::formatTimestampUtc) ?: "Unknown time"
            if (isLastKnown) {
                add("Location captured (last known): $ts")
            } else {
                add("Location captured: $ts")
            }
        } else {
            add("Location: Unavailable")
        }
        add("")
        add("Please contact me or arrange assistance.")
        add("")
        add("SOS ID: $sosId")
    }.joinToString("\n")

    /**
     * Builds the ordered recipient list starting with the configured helpline followed by
     * valid personal contacts, deduplicating identical phone numbers across formatting variants.
     */
    fun buildRecipients(
        helplineName: String,
        helplineNumber: String,
        personalContacts: List<Pair<String, String>>,
    ): List<SosSmsRecipient> {
        val seen = linkedSetOf<String>()
        val out = mutableListOf<SosSmsRecipient>()
        if (ContactPhoneValidator.isValid(helplineNumber)) {
            val norm = ContactPhoneValidator.normalize(helplineNumber)
            seen += ContactPhoneValidator.duplicateKey(norm)
            out += SosSmsRecipient("SMS_HELPLINE", helplineName, norm)
        }
        for ((name, phone) in personalContacts) {
            if (!ContactPhoneValidator.isValid(phone)) continue
            val norm = ContactPhoneValidator.normalize(phone)
            val key = ContactPhoneValidator.duplicateKey(norm)
            if (seen.add(key)) {
                out += SosSmsRecipient("SMS_CONTACT", name.trim().ifEmpty { norm }, norm)
            }
        }
        return out
    }
}

