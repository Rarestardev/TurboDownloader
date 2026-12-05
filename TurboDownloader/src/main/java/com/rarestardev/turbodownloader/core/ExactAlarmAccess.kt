package com.rarestardev.turbodownloader.core

import android.content.Intent

/**
 * Whether the host may schedule exact alarms, and how to ask the user for
 * [android.Manifest.permission.SCHEDULE_EXACT_ALARM] on API 31+.
 *
 * [settingsIntent] is non-null only when [required] is true and [granted] is false.
 * Start it with startActivity. The library also listens for
 * [android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED]
 * and re-arms alarms when the user grants the permission.
 *
 * @param required true on Android 12 (API 31) and later
 * @param granted true when exact alarms are allowed, or always on API 30 and lower
 * @param settingsIntent Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM for this package, or null
 */
data class ExactAlarmAccess(
    val required: Boolean,
    val granted: Boolean,
    val settingsIntent: Intent?
)
