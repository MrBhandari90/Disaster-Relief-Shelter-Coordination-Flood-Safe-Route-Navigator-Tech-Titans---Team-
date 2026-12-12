import com.resq.emergency.data.contacts.ContactPhoneValidator
import com.resq.emergency.data.sos.SosMessageFormatter
import com.resq.emergency.data.sos.SosRetryPolicy

var failures = 0
var count = 0
fun check(name: String, ok: Boolean) { count++; if (!ok) { failures++; println("FAIL $name") } }

fun main() {
    // Contact phone validation & normalization (Stage 1)
    check("valid E.164", ContactPhoneValidator.isValid("+91 99001 39554"))
    check("valid US E.164", ContactPhoneValidator.isValid("+1 (415) 555-2671"))
    check("valid UK E.164", ContactPhoneValidator.isValid("+44 7700 900077"))
    check("valid 10-digit local", ContactPhoneValidator.isValid("9876543210"))
    check("00 international prefix", ContactPhoneValidator.normalize("00919876543210") == "+919876543210")
    check("reject too short", !ContactPhoneValidator.isValid("12345"))
    check("reject empty", !ContactPhoneValidator.isValid("   "))
    check("reject letters only", !ContactPhoneValidator.isValid("abc-def"))
    check("reject +0 prefix", !ContactPhoneValidator.isValid("+0123456789"))

    // Duplicate detection across formatting variants
    val k1 = ContactPhoneValidator.duplicateKey("+91 99001-39554")
    val k2 = ContactPhoneValidator.duplicateKey("+919900139554")
    val k3 = ContactPhoneValidator.duplicateKey("9900139554")
    val k4 = ContactPhoneValidator.duplicateKey("09900139554")
    val kUs = ContactPhoneValidator.duplicateKey("+1 415 555 2671")
    check("duplicate keys match India variants", k1 == k2 && k2 == k3 && k3 == k4)
    check("different countries do not collide", k1 != kUs)

    // SMS formatting (Stage 3)
    val fullMsg = SosMessageFormatter.format(
        userName = "Asha Rao",
        description = "Water rising on ground floor",
        latitude = 15.351902,
        longitude = 75.137667,
        capturedAtMs = 1_700_000_000_000L,
        isLastKnown = false,
        sosId = "sos-123",
    )
    check("SMS header", fullMsg.startsWith("RESQ EMERGENCY SOS\n\nI need immediate assistance."))
    check("SMS name", fullMsg.contains("Name: Asha Rao"))
    check("SMS situation included", fullMsg.contains("Situation: Water rising on ground floor"))
    check("SMS exact location", fullMsg.contains("Location: 15.351902, 75.137667"))
    check("SMS Google Maps link", fullMsg.contains("Map: https://maps.google.com/?q=15.351902,75.137667"))
    check("SMS timestamp", fullMsg.contains("Location captured: 2023-11-14 22:13:20 UTC"))
    check("SMS id", fullMsg.endsWith("SOS ID: sos-123"))

    val noDescLastKnown = SosMessageFormatter.format(
        userName = "Asha Rao",
        description = "   ",
        latitude = 15.351902,
        longitude = 75.137667,
        capturedAtMs = 1_700_000_000_000L,
        isLastKnown = true,
        sosId = "sos-456",
    )
    check("empty situation omitted", !noDescLastKnown.contains("Situation:"))
    check("last known location labelled", noDescLastKnown.contains("Location (last known): 15.351902, 75.137667"))
    check("last known time labelled", noDescLastKnown.contains("Location captured (last known): 2023-11-14 22:13:20 UTC"))

    val noLoc = SosMessageFormatter.format(
        userName = "Asha Rao",
        description = null,
        latitude = null,
        longitude = null,
        capturedAtMs = null,
        isLastKnown = false,
        sosId = "sos-789",
    )
    check("no location unavailable", noLoc.contains("Location: Unavailable") && !noLoc.contains("Map:") && !noLoc.contains("Location captured"))

    // Recipient deduplication (helpline + duplicate personal numbers + invalid number)
    val recipients = SosMessageFormatter.buildRecipients(
        helplineName = "ResQ Helpline",
        helplineNumber = "+91 9900139554",
        personalContacts = listOf(
            "Helpline Copy" to "9900139554",
            "Mom" to "+91 98765-43210",
            "Mom Dup" to "9876543210",
            "Bad" to "123",
            "Friend US" to "+1 (415) 555-2671",
        ),
    )
    check("recipients deduplicated and ordered", recipients.map { it.phoneNumber } == listOf("+919900139554", "+919876543210", "+14155552671"))
    check("helpline channel preserved", recipients.first().channel == "SMS_HELPLINE")

    // SMS retry policy (Stage 5)
    check("pending under cap retries", SosRetryPolicy.canAutoRetrySms("PENDING", 0, "Cellular network unavailable."))
    check("no-service failure retries", SosRetryPolicy.canAutoRetrySms("FAILED", 1, "No cellular service."))
    check("permission denied retries once granted", SosRetryPolicy.canAutoRetrySms("FAILED", 1, "SMS permission not granted."))
    check("bounded attempts cap stops retry", !SosRetryPolicy.canAutoRetrySms("PENDING", 3, "No cellular service."))
    check("uncertain SENDING never auto-retries", !SosRetryPolicy.canAutoRetrySms("SENDING", 1, null))
    check("SMS_SENT never auto-retries", !SosRetryPolicy.canAutoRetrySms("SMS_SENT", 1, null))
    check("SMS_DELIVERED never auto-retries", !SosRetryPolicy.canAutoRetrySms("SMS_DELIVERED", 1, null))
    check("invalid number failure does not auto-retry", !SosRetryPolicy.canAutoRetrySms("FAILED", 1, "Invalid phone number."))

    println("$count checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
