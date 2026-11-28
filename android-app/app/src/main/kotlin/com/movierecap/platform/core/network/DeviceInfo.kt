package com.movierecap.platform.core.network

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.UUID

/** Stable-per-install device identifier + human-readable device name. */
object DeviceInfo {
    fun deviceId(context: Context): String {
        val s = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        return if (s.isNullOrBlank()) {
            // ANDROID_ID can be null on some b0rken devices; fall back to a
            // random id regenerated on each install (acceptable for session id).
            UUID.randomUUID().toString()
        } else {
            "android." + s.hashCode().toUInt().toString(16)
        }
    }

    fun deviceName(context: Context): String {
        val model = Build.MODEL ?: "unknown"
        val manufacturer = Build.MANUFACTURER ?: "unknown"
        return "$manufacturer $model"
    }
}