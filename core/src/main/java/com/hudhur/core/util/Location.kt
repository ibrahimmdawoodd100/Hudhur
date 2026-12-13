package com.hudhur.core.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class Fix(val lat: Double, val lng: Double, val accuracyM: Double, val mock: Boolean)

object LocationHelper {
    val permissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** A fresh high-accuracy fix (never a stale cached one), or null on timeout. */
    @SuppressLint("MissingPermission")
    suspend fun currentFix(context: Context, timeoutMs: Long = 20_000): Fix? {
        if (!hasPermission(context)) return null
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cts = CancellationTokenSource()
        val loc = withTimeoutOrNull(timeoutMs) {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
        } ?: run { cts.cancel(); return null }
        val mock = if (Build.VERSION.SDK_INT >= 31) loc.isMock else @Suppress("DEPRECATION") loc.isFromMockProvider
        return Fix(loc.latitude, loc.longitude, loc.accuracy.toDouble(), mock)
    }
}

object Places {
    /** Short place name for coordinates (the old nominatim reverse lookup), or "lat, lng". */
    @Suppress("DEPRECATION")
    suspend fun name(context: Context, lat: Double, lng: Double): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val g = android.location.Geocoder(context, java.util.Locale("ar"))
            val a = g.getFromLocation(lat, lng, 1)?.firstOrNull()
            listOfNotNull(a?.thoroughfare ?: a?.featureName, a?.subLocality, a?.locality).distinct().take(3).joinToString("، ").ifBlank { null }
        }.getOrNull() ?: "%.4f, %.4f".format(lat, lng)
    }

    @Suppress("DEPRECATION")
    suspend fun search(context: Context, q: String): Pair<Double, Double>? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { android.location.Geocoder(context).getFromLocationName(q, 1)?.firstOrNull()?.let { it.latitude to it.longitude } }.getOrNull()
    }
}
