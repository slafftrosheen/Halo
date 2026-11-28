package com.halo.app.everyday.collectors.android

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.halo.app.everyday.collectors.OfflineCity
import com.halo.app.everyday.collectors.OfflineCityCatalogue
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Resolve a foreground fix to a bundled city without sending the fix to a geocoder. */
internal object PhoneCity {
    const val permission = Manifest.permission.ACCESS_COARSE_LOCATION

    fun permitted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun resolve(context: Context, catalogue: OfflineCityCatalogue): OfflineCity? {
        if (!permitted(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = manager.getProviders(true).filter {
            it == "fused" || it == LocationManager.NETWORK_PROVIDER || it == LocationManager.GPS_PROVIDER
        }
        if (providers.isEmpty()) return null
        val fix = withTimeoutOrNull(8_000) {
            coroutineScope {
                val results = Channel<Location?>(providers.size)
                val requests = providers.map { provider ->
                    launch {
                        val location = try {
                            suspendCancellableCoroutine<Location?> { continuation ->
                                val signal = CancellationSignal()
                                continuation.invokeOnCancellation { signal.cancel() }
                                LocationManagerCompat.getCurrentLocation(manager, provider, signal,
                                    ContextCompat.getMainExecutor(context)) { value ->
                                    if (continuation.isActive) continuation.resume(value)
                                }
                            }
                        } catch (_: SecurityException) { null }
                        catch (_: IllegalArgumentException) { null }
                        results.send(location)
                    }
                }
                try {
                    var location: Location? = null
                    var pending = providers.size
                    while (location == null && pending > 0) {
                        location = results.receive()
                        pending--
                    }
                    location
                } finally {
                    requests.forEach { it.cancel() }
                }
            }
        } ?: return null
        if (!permitted(context)) return null
        return catalogue.nearest(fix.latitude, fix.longitude, limitKm = 50.0)
    }
}
