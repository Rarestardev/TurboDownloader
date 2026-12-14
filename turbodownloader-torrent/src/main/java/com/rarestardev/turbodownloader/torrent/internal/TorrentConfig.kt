package com.rarestardev.turbodownloader.torrent.internal

/**
 * Settings of the libtorrent session, chosen with `TurboTorrent.Builder`.
 *
 * @property listenInterfaces libtorrent `listen_interfaces`; port 0 lets the system pick one.
 * @property downloadRateLimit bytes per second, 0 for unlimited.
 * @property uploadRateLimit bytes per second, 0 for unlimited.
 */
internal data class TorrentConfig(
    val dhtEnabled: Boolean = true,
    val lsdEnabled: Boolean = true,
    val listenInterfaces: String = "0.0.0.0:0,[::]:0",
    val downloadRateLimit: Int = 0,
    val uploadRateLimit: Int = 0,
    val showNotifications: Boolean = true
)
