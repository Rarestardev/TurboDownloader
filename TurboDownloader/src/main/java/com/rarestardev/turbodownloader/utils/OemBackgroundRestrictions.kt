package com.rarestardev.turbodownloader.utils

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri

/**
 * Helpers for OEM / battery restrictions that can silently drop scheduled alarms
 * (MIUI Autostart, vendor battery savers, and Android's battery-optimization list).
 * The library cannot grant these settings itself and does not declare
 * `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (restricted on Google Play).
 *
 * On Xiaomi / MIUI also ask the user to enable Autostart for the host app
 * (Settings → Apps → Autostart). That screen has no stable public intent.
 */
object OemBackgroundRestrictions {

    /**
     * True when the host is already on the system's battery-optimization exemption
     * list. The host's minSdk is 24, so this API is always present.
     */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return pm.isIgnoringBatteryOptimizations(context.applicationContext.packageName)
    }

    /**
     * Opens the host app's system settings page, where the user can disable battery
     * restrictions. No special permission is required.
     */
    fun appDetailsSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.applicationContext.packageName}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Opens the system list of battery-optimized apps.
     * No special permission is required to show this screen.
     */
    fun batteryOptimizationListIntent(): Intent {
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
