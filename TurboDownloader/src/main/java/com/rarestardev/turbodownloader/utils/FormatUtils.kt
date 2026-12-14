package com.rarestardev.turbodownloader.utils

import android.annotation.SuppressLint
import java.util.Locale

/** Formatting helpers for speeds, remaining times and sizes. */
object FormatUtils {

    private val BYTE_UNITS = arrayOf("B", "KB", "MB", "GB", "TB")

    /**
     * Formats [bytesPerSec] as `B/s`, `KB/s` or `MB/s` (for example `2.3 MB/s`).
     * Zero or negative returns `0 KB/s`.
     */
    @SuppressLint("DefaultLocale")
    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0) return "0 KB/s"

        val kb = bytesPerSec / 1024.0
        val mb = kb / 1024.0

        return when {
            mb >= 1 -> String.format("%.1f MB/s", mb)
            kb >= 1 -> String.format("%.0f KB/s", kb)
            else -> "$bytesPerSec B/s"
        }
    }

    /**
     * Formats a remaining time in [seconds] as `45s`, `3m 20s` or `1h 5m`.
     * A negative value (unknown) returns `--`.
     */
    fun formatEta(seconds: Long): String {
        if (seconds < 0) return "--"
        if (seconds < 60) return "${seconds}s"

        val minutes = seconds / 60
        val sec = seconds % 60

        if (minutes < 60) {
            return "${minutes}m ${sec}s"
        }

        val hours = minutes / 60
        val min = minutes % 60

        return "${hours}h ${min}m"
    }

    /**
     * Human-readable size with binary units (1 KB = 1024 B), used by the notifications
     * (since 1.6.0). Examples: `0 B`, `512 B`, `1.5 KB`, `120.5 MB`, `1.20 GB`.
     *
     * - Bytes are shown without decimals, KB/MB with one decimal, GB/TB with two.
     * - Always formatted with [Locale.US] (Latin digits, `.` as separator) so the text looks the
     *   same on every device language.
     * - A negative value (unknown size) returns `"?"`.
     */
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "?"
        if (bytes < 1024) return "$bytes B"
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < BYTE_UNITS.lastIndex) {
            value /= 1024
            unit++
        }
        val pattern = if (unit >= 3) "%.2f %s" else "%.1f %s"
        return String.format(Locale.US, pattern, value, BYTE_UNITS[unit])
    }

    /**
     * Speed with the same units as [formatBytes] plus `/s`, e.g. `2.3 MB/s` (since 1.6.0).
     * Zero or negative speed returns `0 B/s`. Uses [Locale.US].
     */
    fun formatBytesPerSecond(bytesPerSec: Long): String =
        if (bytesPerSec <= 0) "0 B/s" else "${formatBytes(bytesPerSec)}/s"

    /**
     * Downloaded and total size, e.g. `120.5 MB / 1.20 GB` (since 1.6.0).
     * When [totalBytes] is unknown (`<= 0`) only the downloaded size is returned.
     */
    fun formatProgressBytes(downloadedBytes: Long, totalBytes: Long): String =
        if (totalBytes > 0) {
            "${formatBytes(downloadedBytes.coerceAtLeast(0))} / ${formatBytes(totalBytes)}"
        } else {
            formatBytes(downloadedBytes.coerceAtLeast(0))
        }
}
