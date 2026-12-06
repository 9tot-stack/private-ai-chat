package com.privateai.chat

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import com.privateai.chat.core.GeoPoint
import com.privateai.chat.core.LocationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Gets an approximate location ONCE, only when a search needs it and the user allowed it.
 * No background updates, no listener left running, nothing stored.
 */
class LocationHelper(
    private val context: Context,
    /** Shows the system permission dialog and returns whether it was granted. */
    private val requestPermission: suspend () -> Boolean,
) : LocationProvider {

    private fun granted() =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override suspend fun currentLocation(): GeoPoint? {
        if (!granted() && !requestPermission()) return null
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(15_000) { fetchOnce() }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchOnce(): GeoPoint? = suspendCancellableCoroutine { cont ->
        val lm = context.getSystemService(LocationManager::class.java)
        val provider = when {
            lm == null -> null
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> null
        }
        if (lm == null || provider == null) { cont.resume(null); return@suspendCancellableCoroutine }
        val deliver = { loc: Location? -> if (cont.isActive) cont.resume(loc?.let { GeoPoint(it.latitude, it.longitude) }) }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                lm.getCurrentLocation(provider, signal, context.mainExecutor) { deliver(it) }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) { lm.removeUpdates(this); deliver(location) }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) { lm.removeUpdates(this); deliver(null) }
                }
                cont.invokeOnCancellation { lm.removeUpdates(listener) }
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
        } catch (e: SecurityException) {
            deliver(null)
        }
    }
}
