package com.resq.emergency.data

import java.net.URI

/** Pure Kotlin URL validation & normalization so JVM checks can verify it directly. */
object ServerUrlValidator {
    fun normalize(raw: String, allowHttp: Boolean): Result<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Enter a backend server URL."))
        if (trimmed.any { it.isWhitespace() }) {
            return Result.failure(IllegalArgumentException("URL cannot contain spaces."))
        }
        val lower = trimmed.lowercase()
        val isHttps = lower.startsWith("https://")
        val isHttp = lower.startsWith("http://")
        if (!isHttps && !isHttp) {
            return Result.failure(IllegalArgumentException("URL must start with https:// or http://."))
        }
        if (isHttp && !allowHttp) {
            return Result.failure(IllegalArgumentException("Release builds require an https:// URL."))
        }
        val parsed = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid server URL format."))
        if (parsed.host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("URL must include a valid host name or IP."))
        }
        if (!parsed.query.isNullOrEmpty() || !parsed.fragment.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Base URL must not include query parameters or fragments."))
        }
        val withSlash = if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        return Result.success(withSlash)
    }
}

