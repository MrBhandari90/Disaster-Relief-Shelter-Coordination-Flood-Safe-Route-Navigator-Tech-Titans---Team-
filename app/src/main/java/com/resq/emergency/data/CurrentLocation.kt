package com.resq.emergency.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Looper
import androidx.core.location.LocationListenerCompat
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

data class LocationCapture(
    val location: Location?,
    val isLastKnown: Boolean,
)

fun googleMapsUrl(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", latitude, longitude)

private fun orderedProviders(
    context: Context,
    manager: LocationManager,
    fineGranted: Boolean,
): List<String> {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val offline = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
    val gps = if (fineGranted) LocationManager.GPS_PROVIDER else null
    val fused = if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null
    return listOfNotNull(
        if (offline) gps else fused,
        LocationManager.NETWORK_PROVIDER,
        if (offline) fused else gps,
        LocationManager.PASSIVE_PROVIDER,
    ).distinct().filter { it in manager.allProviders && manager.isProviderEnabled(it) }
}

/**
 * Foreground fix using platform LocationManager across all active permitted providers
 * simultaneously so indoor network/fused and outdoor GNSS fixes succeed without stalling
 * on a single inactive provider.
 */
@SuppressLint("MissingPermission")
suspend fun currentLocation(
    context: Context,
    fineGranted: Boolean,
    timeoutMs: Long = 30_000L,
): Location? {
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = orderedProviders(context, manager, fineGranted)
        .filter { it != LocationManager.PASSIVE_PROVIDER }
    if (providers.isEmpty()) return null

    return withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { continuation ->
            val listeners = mutableListOf<LocationListenerCompat>()
            fun cleanup() {
                listeners.forEach { l -> runCatching { manager.removeUpdates(l) } }
                listeners.clear()
            }
            continuation.invokeOnCancellation { cleanup() }

            providers.forEach { provider ->
                val listener = object : LocationListenerCompat {
                    override fun onLocationChanged(location: Location) {
                        cleanup()
                        if (continuation.isActive) continuation.resume(location)
                    }
                }
                listeners += listener
                runCatching {
                    manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                }
            }
            if (listeners.isEmpty() && continuation.isActive) {
                continuation.resume(null)
            }
        }
    }
}

/** Returns the most recent cached system fix across permitted providers, or null. */
@SuppressLint("MissingPermission")
fun lastKnownLocation(context: Context, fineGranted: Boolean): Location? {
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val candidates = listOfNotNull(
        if (fineGranted) LocationManager.GPS_PROVIDER else null,
        if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER,
    ).distinct().filter { it in manager.allProviders }
    return candidates.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

/**
 * Bounded SOS location capture: tries briefly for a fresh fix across all active providers,
 * then falls back immediately to the most recent saved fix (labelled last-known).
 */
suspend fun captureBestSosLocation(
    context: Context,
    fineGranted: Boolean,
    timeoutMs: Long = 5_000L,
): LocationCapture {
    val fresh = currentLocation(context, fineGranted, timeoutMs)
    if (fresh != null) return LocationCapture(fresh, isLastKnown = false)
    val last = lastKnownLocation(context, fineGranted)
    return if (last != null) LocationCapture(last, isLastKnown = true)
    else LocationCapture(null, isLastKnown = false)
}
