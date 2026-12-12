package com.resq.emergency.data

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/**
 * Translates backend health HTTP responses and transport exceptions into concise,
 * actionable user-facing diagnostics without swallowing TLS or auth failures.
 */
object BackendErrorFormatter {
    fun formatHttpError(code: Int, body: String = ""): String {
        val lowerBody = body.lowercase()
        return when {
            code == 530 || "error code: 1033" in lowerBody || "cloudflare tunnel" in lowerBody ->
                "Cloudflare Tunnel is offline (HTTP $code). Restart start_server.bat and update the tunnel URL in Profile."
            code == 502 || code == 504 ->
                "Tunnel reached Cloudflare edge, but the local backend did not respond (HTTP $code)."
            code == 503 ->
                "Backend database or service unavailable (HTTP 503)."
            code == 404 ->
                "Health endpoint not found (HTTP 404). Verify the server URL in Profile."
            code == 401 || code == 403 ->
                "Authentication rejected (HTTP $code). Sign in again."
            else -> "Backend returned HTTP $code."
        }
    }

    fun formatThrowable(error: Throwable): String {
        val root = rootCause(error)
        return when (root) {
            is UnknownHostException ->
                "DNS lookup failed — check internet access or verify the server URL."
            is SSLHandshakeException ->
                "TLS handshake failed — verify HTTPS certificate and device clock."
            is SSLException ->
                "Secure connection (TLS/SSL) failed: ${root.message ?: "certificate error"}."
            is SocketTimeoutException ->
                "Connection timed out — server or tunnel did not respond."
            is ConnectException ->
                "Connection refused — backend is not reachable at the configured address."
            else -> {
                val msg = root.message?.trim().orEmpty()
                if (msg.isNotEmpty()) msg else "Cannot reach ResQ backend (${root::class.simpleName})."
            }
        }
    }

    private fun rootCause(error: Throwable): Throwable {
        var current = error
        var depth = 0
        while (current.cause != null && current.cause !== current && depth < 8) {
            current = current.cause!!
            depth++
        }
        return current
    }
}

