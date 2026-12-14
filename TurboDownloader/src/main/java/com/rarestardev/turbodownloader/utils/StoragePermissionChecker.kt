package com.rarestardev.turbodownloader.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Checks the storage permission needed to save files below Android 10. */
object StoragePermissionChecker {
    /**
     * True on Android 10 (API 29) and later, where no permission is needed to save in `Download`.
     * Below Android 10, true only when `WRITE_EXTERNAL_STORAGE` is granted. The host app must
     * request that permission at runtime before downloading on those versions.
     */
    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
}