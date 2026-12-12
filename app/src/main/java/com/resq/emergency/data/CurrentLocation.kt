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
    return listOfNotNull(
        // Without internet the satellite receiver is the dependable source.
        if (offline) gps else null,
        if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
        LocationManager.NETWORK_PROVIDER,
        gps,
    ).distinct().filter { it in manager.allProviders && manager.isProviderEnabled(it) }
}

/**
 * One foreground fix from the platform LocationManager (no Google Play Services).
 * The caller must already hold coarse or fine permission.
 */
@SuppressLint("MissingPermission")
suspend fun currentLocation(
    context: Context,
    fineGranted: Boolean,
    timeoutMs: Long = 30_000L,
): Location? {
    val manager = context.getSystemService(LocationManager::class.java)
    val provider = orderedProviders(context, manager, fineGranted).firstOrNull() ?: return null

    return withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : LocationListenerCompat {
                override fun onLocationChanged(location: Location) {
                    manager.removeUpdates(this)
                    if (continuation.isActive) continuation.resume(location)
                }
            }
            continuation.invokeOnCancellation { manager.removeUpdates(listener) }
            manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
        }
    }
}

/** Returns the most recent cached system fix across permitted providers, or null. */
@SuppressLint("MissingPermission")
fun lastKnownLocation(context: Context, fineGranted: Boolean): Location? {
    val manager = context.getSystemService(LocationManager::class.java)
    val candidates = listOfNotNull(
        if (fineGranted) LocationManager.GPS_PROVIDER else null,
        if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
        LocationManager.NETWORK_PROVIDER,
        if (fineGranted) LocationManager.PASSIVE_PROVIDER else null,
    ).filter { it in manager.allProviders }
    return candidates.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

/**
 * Bounded SOS location capture: tries briefly for a fresh fix, then falls back immediately
 * to the most recent saved fix (labelled last-known) so emergency sending is never delayed.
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
