package com.hudhur.core.util

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

object Device {
    /**
     * Stable per (device, app signing key, user profile); survives reinstall.
     * Hashed so the raw ANDROID_ID never leaves the phone.
     */
    @SuppressLint("HardwareIds")
    fun id(context: Context): String {
        val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
        val digest = MessageDigest.getInstance("SHA-256").digest(("hudhur:" + raw).toByteArray())
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }
}

object Geo {
    private const val M_PER_DEG = 111_320.0

    /**
     * Equirectangular distance — the exact same formula the security rules evaluate,
     * so the in-app indicator and the server decision never disagree.
     */
    fun distanceM(lat: Double, lng: Double, bLat: Double, bLng: Double, cosLat: Double): Double {
        val dy = (lat - bLat) * M_PER_DEG
        val dx = (lng - bLng) * M_PER_DEG * cosLat
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    fun cosLat(lat: Double) = kotlin.math.cos(Math.toRadians(lat))
}
