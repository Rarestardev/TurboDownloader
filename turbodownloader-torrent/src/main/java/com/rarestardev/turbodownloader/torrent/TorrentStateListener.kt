package com.rarestardev.turbodownloader.torrent

/**
 * Java-friendly observer of every torrent, registered with [TurboTorrent.addStateListener].
 *
 * It is a `fun interface`, so Java code can pass a lambda:
 *
 * ```java
 * torrent.addStateListener(states -> render(states));
 * ```
 */
fun interface TorrentStateListener {
    /**
     * Called with the current state of every known torrent, keyed by torrent id, once right
     * after registration and then whenever something changes (about once per second while a
     * torrent is active). Runs on the main thread unless another executor was given.
     */
    fun onTorrentStatesChanged(states: Map<String, TorrentState>)
}
