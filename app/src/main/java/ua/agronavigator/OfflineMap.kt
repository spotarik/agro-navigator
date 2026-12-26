package ua.agronavigator

import android.content.Context
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.math.cos

/** Saves the map around a point. OpenFreeMap allows 3,000 tiles and 50 MB per download. */
class OfflineMap(private val context: Context) {
    fun interface Listener { fun onProgress(percent: Int, done: Boolean, failed: Boolean) }

    fun download(lat: Double, lon: Double, listener: Listener) {
        val dLat = RADIUS_KM / 111.2
        val dLon = dLat / cos(Math.toRadians(lat))
        val bounds = LatLngBounds.Builder()
            .include(LatLng(lat + dLat, lon + dLon))
            .include(LatLng(lat - dLat, lon - dLon))
            .build()
        val definition = OfflineTilePyramidRegionDefinition(
            MAP_STYLE, bounds, 5.0, 14.0, context.resources.displayMetrics.density
        )
        OfflineManager.getInstance(context).createOfflineRegion(
            definition, ByteArray(0),
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) = start(offlineRegion, listener)
                override fun onError(error: String) = listener.onProgress(0, false, true)
            }
        )
    }

    private fun start(region: OfflineRegion, listener: Listener) {
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                val percent = if (status.requiredResourceCount > 0) {
                    (100 * status.completedResourceCount / status.requiredResourceCount).toInt()
                } else 0
                if (status.completedResourceSize > MAX_BYTES) {
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    listener.onProgress(percent, true, false)
                    return
                }
                if (status.isComplete) region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                listener.onProgress(percent, status.isComplete, false)
            }

            // The downloader retries by itself when the connection returns.
            override fun onError(error: OfflineRegionError) = listener.onProgress(0, false, true)

            override fun mapboxTileCountLimitExceeded(limit: Long) = listener.onProgress(0, false, true)
        })
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    companion object {
        const val RADIUS_KM = 30
        private const val MAX_BYTES = 50_000_000L
    }
}
