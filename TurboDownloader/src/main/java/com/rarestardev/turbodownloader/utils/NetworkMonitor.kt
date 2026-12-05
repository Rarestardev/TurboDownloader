package com.rarestardev.turbodownloader.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Network check based on `ConnectivityManager` (since 1.6.0). Replaces the old TCP probe to
 * `8.8.8.8:53`, which could be filtered and then made `startDownload` wait ~25 s and give up
 * although the device was online. Needs `ACCESS_NETWORK_STATE` (declared in the library
 * manifest). The rule itself is [NetworkPolicy]: INTERNET (+ not suspended), VALIDATED not
 * required.
 *
 * Errors never block a download: if the service or the permission is missing the network is
 * treated as available and the transfer's own retry loop reports real failures.
 */
internal class NetworkMonitor(context: Context) {

    // Resolved on first use, and with a safe cast, so building TurboDownloader never fails
    // (mocked contexts in unit tests return a plain Object here).
    private val connectivity: ConnectivityManager? by lazy {
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }

    /** True when the default network is usable now. Does no I/O; safe on the main thread. */
    fun isNetworkAvailable(): Boolean {
        val cm = connectivity ?: return true
        return try {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            isUsable(caps)
        } catch (e: SecurityException) {
            Log.w(TurboConstants.TURBO_DOWNLOADER_LOG, "Network state unreadable: ${e.message}")
            true
        }
    }

    /**
     * Returns true as soon as a usable default network exists, or false after [timeoutMillis].
     * Uses a `NetworkCallback`, so it returns the moment the network comes back instead of
     * polling. The callback is always unregistered.
     */
    suspend fun awaitNetwork(timeoutMillis: Long): Boolean {
        if (isNetworkAvailable()) return true
        val cm = connectivity ?: return true
        val available = CompletableDeferred<Unit>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (isUsable(caps)) available.complete(Unit)
            }
        }
        try {
            cm.registerDefaultNetworkCallback(callback)
        } catch (e: RuntimeException) {
            // SecurityException or too many callbacks: fall back to a single read.
            Log.w(TurboConstants.TURBO_DOWNLOADER_LOG, "Network callback unavailable: ${e.message}")
            return isNetworkAvailable()
        }
        return try {
            // Re-check after registering, so a change between the first check and the
            // registration is not missed.
            if (isNetworkAvailable()) available.complete(Unit)
            withTimeoutOrNull(timeoutMillis) { available.await() } != null
        } finally {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }

    /**
     * First checks [isNetworkAvailable], then waits up to [maxAttempts] times
     * with [awaitNetwork] for [stepMillis] each. Returns true as soon as a
     * usable network appears. [onAttemptFailed] is called after a failed
     * attempt when another wait will follow.
     */
    suspend fun waitUntilAvailable(
        maxAttempts: Int,
        stepMillis: Long,
        onAttemptFailed: (attempt: Int, maxAttempts: Int, stepMillis: Long) -> Unit = { _, _, _ -> }
    ): Boolean {
        var attempt = 1
        while (true) {
            val available = if (attempt == 1) {
                isNetworkAvailable()
            } else {
                awaitNetwork(stepMillis)
            }
            if (available) return true
            if (attempt >= maxAttempts) return false
            onAttemptFailed(attempt, maxAttempts, stepMillis)
            attempt++
        }
    }

    private fun isUsable(caps: NetworkCapabilities): Boolean = NetworkPolicy.isUsable(
        hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        notSuspended = Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
    )
}
