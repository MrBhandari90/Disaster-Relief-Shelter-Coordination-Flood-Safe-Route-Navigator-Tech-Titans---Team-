package com.resq.emergency.presentation.map

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.resq.emergency.BuildConfig
import com.resq.emergency.core.theme.Spacing
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.*

private const val MAX_SPAN_DEGREES = 0.3
private const val MAX_ZOOM = 14.0
private const val MAX_TILES = 3_000L
private const val MAX_BYTES = 50L * 1024 * 1024

/** OpenStreetMap's own servers forbid bulk download, whatever the build flag says. */
val offlinePackAllowed = BuildConfig.OFFLINE_MAPS &&
    !BuildConfig.MAP_STYLE_URL.contains("openstreetmap.org", ignoreCase = true)

/** One small regional pack: download the visible area, show progress, delete. */
@Composable
fun OfflinePackDialog(bounds: LatLngBounds?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { OfflineManager.getInstance(context).apply { setOfflineMapboxTileCountLimit(MAX_TILES) } }
    var pack by remember { mutableStateOf<OfflineRegion?>(null) }
    var message by remember { mutableStateOf("Checking saved map…") }
    var busy by remember { mutableStateOf(false) }

    fun watch(region: OfflineRegion, start: Boolean) {
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            fun stop(reason: String) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                busy = false
                message = reason
            }

            override fun onStatusChanged(status: OfflineRegionStatus) {
                val mb = status.completedResourceSize / (1024 * 1024)
                when {
                    status.isComplete -> stop("Offline map ready ($mb MB).")
                    status.completedResourceSize > MAX_BYTES -> stop("Stopped at the 50 MB limit. Delete and zoom in.")
                    status.downloadState == OfflineRegion.STATE_ACTIVE -> {
                        busy = true
                        message = "Downloading: ${status.completedResourceCount} of " +
                            "${status.requiredResourceCount} files, $mb MB"
                    }
                    else -> message = "Incomplete map saved ($mb MB). Delete it and download again."
                }
            }

            override fun onError(error: OfflineRegionError) {
                message = "Download problem: ${error.message}. It resumes when the tile server is reachable."
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) = stop("Area too large ($limit tile limit).")
        })
        if (start) {
            busy = true
            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        }
        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                if (!start && status != null) {
                    message = if (status.isComplete) {
                        "Offline map saved (${status.completedResourceSize / (1024 * 1024)} MB)."
                    } else "Incomplete map saved. Delete it and download again."
                }
            }

            override fun onError(error: String?) { message = "Could not read the saved map." }
        })
    }

    DisposableEffect(Unit) {
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val found = offlineRegions?.firstOrNull()
                pack = found
                if (found == null) message = "No offline map saved." else watch(found, start = false)
            }

            override fun onError(error: String) { message = error }
        })
        // Closing the dialog pauses the download; the pack stays and can be deleted.
        onDispose {
            pack?.setObserver(null)
            pack?.setDownloadState(OfflineRegion.STATE_INACTIVE)
        }
    }

    fun download() {
        val area = bounds ?: return
        if (area.latitudeSpan > MAX_SPAN_DEGREES || area.longitudeSpan > MAX_SPAN_DEGREES) {
            message = "Zoom in to a town-sized area first."
            return
        }
        busy = true
        val definition = OfflineTilePyramidRegionDefinition(
            BuildConfig.MAP_STYLE_URL, area, 8.0, MAX_ZOOM, context.resources.displayMetrics.density,
        )
        manager.createOfflineRegion(
            definition, "resq".toByteArray(),
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    pack = offlineRegion
                    watch(offlineRegion, start = true)
                }

                override fun onError(error: String) { busy = false; message = error }
            },
        )
    }

    fun delete() {
        val region = pack ?: return
        region.setObserver(null)
        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() { pack = null; busy = false; message = "Offline map deleted." }
            override fun onError(error: String) { message = error }
        })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Offline map") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(message)
                if (busy) LinearProgressIndicator()
                Text("One area, at most 50 MB. New routes still need the ResQ server.")
                Text("Map data © OpenStreetMap contributors.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (pack == null) TextButton(onClick = ::download, enabled = !busy && bounds != null) {
                Text("Download visible area")
            } else TextButton(onClick = ::delete) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
