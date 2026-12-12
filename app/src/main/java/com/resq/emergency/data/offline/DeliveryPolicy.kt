package com.resq.emergency.data.offline

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.cancellation.CancellationException

/* Pure Kotlin (no Android imports) so it can be tested on a plain JVM. */

enum class Outcome { RECEIVED, RETRY_LATER, PAUSED, STOP }

const val SIGN_IN_MESSAGE = "Not sent. Sign in again to send it."
const val OTHER_ACCOUNT_MESSAGE = "Saved under a different account. Sign in with that account to send it."

data class Attempt<T>(val outcome: Outcome, val receipt: T? = null, val error: Throwable? = null)

fun outcomeForHttp(code: Int): Outcome = when {
    code == 401 -> Outcome.PAUSED
    code in 400..499 && code != 408 && code != 425 && code != 429 -> Outcome.STOP
    else -> Outcome.RETRY_LATER
}

/**
 * Sends one queued item. The same token is used to check the account and to send, so an item
 * can never go out under an account that signed in between the two calls.
 * RECEIVED only when the server answered with a record id.
 */
suspend fun <T> attempt(
    token: String?,
    owner: String,
    accountOf: suspend (auth: String) -> String?,
    send: suspend (auth: String) -> T,
    receiptId: (T) -> String?,
    httpCode: (Throwable) -> Int?,
): Attempt<T> {
    if (token == null) return Attempt(Outcome.PAUSED)
    val auth = "Bearer $token"
    return try {
        val account = accountOf(auth)
        when {
            account.isNullOrBlank() -> Attempt(Outcome.RETRY_LATER) // not a ResQ answer
            account != owner -> Attempt(Outcome.PAUSED)
            else -> {
                val receipt = send(auth)
                if (receiptId(receipt).isNullOrBlank()) Attempt(Outcome.RETRY_LATER)
                else Attempt(Outcome.RECEIVED, receipt)
            }
        }
    } catch (c: CancellationException) {
        throw c
    } catch (e: Exception) {
        // No HTTP status (offline, timeout, captive portal page) is always worth retrying.
        Attempt(httpCode(e)?.let(::outcomeForHttp) ?: Outcome.RETRY_LATER, error = e)
    }
}

const val SHELTER_STALE_MS = 30 * 60_000L
const val HAZARD_STALE_MS = 15 * 60_000L
const val ROUTE_STALE_MS = 30 * 60_000L

/** A clock that moved backwards also counts as stale: the age is unknown. */
fun isStale(savedAtMs: Long, nowMs: Long, maxAgeMs: Long) =
    savedAtMs <= 0 || nowMs < savedAtMs || nowMs - savedAtMs > maxAgeMs

/** A download may replace a cache only when it contains everything the server has. */
fun isCompleteDownload(received: Int, total: Int) = total >= 0 && received >= total

/** Server times are UTC ISO-8601. Unreadable values count as not expired. */
fun isExpired(expiresAt: String?, nowMs: Long): Boolean {
    if (expiresAt == null || expiresAt.length < 19) return false
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
    val at = runCatching { format.parse(expiresAt.substring(0, 19))?.time }.getOrNull() ?: return false
    return at <= nowMs
}
