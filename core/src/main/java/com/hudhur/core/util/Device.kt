package com.hudhur.core.util

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

object Device {
    /**
     * Stable fingerprint of this phone for this app (the old getDeviceFingerprint).
     * ANDROID_ID survives reinstalling the app, so one phone can't pose as a new device.
     */
    @SuppressLint("HardwareIds")
    fun fingerprint(ctx: Context): String {
        val id = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
            .ifBlank { com.hudhur.core.data.Store(ctx).deviceId }
        return MessageDigest.getInstance("SHA-256").digest(("basma:" + id).toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
    }
}
