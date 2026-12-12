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
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One foreground fix from the platform LocationManager (no Google Play Services).
 * The caller must already hold coarse or fine permission.
 */
@SuppressLint("MissingPermission")
suspend fun currentLocation(context: Context, fineGranted: Boolean): Location? {
    val manager = context.getSystemService(LocationManager::class.java)
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val offline = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
    val gps = if (fineGranted) LocationManager.GPS_PROVIDER else null
    val provider = listOfNotNull(
        // Without internet the satellite receiver is the dependable source.
        if (offline) gps else null,
        if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
        LocationManager.NETWORK_PROVIDER,
        gps,
    ).firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null

    return withTimeoutOrNull(30_000) {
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
