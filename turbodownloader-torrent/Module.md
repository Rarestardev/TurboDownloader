# Module TurboDownloader Torrent

Optional BitTorrent add-on for TurboDownloader (since 1.9.0). Start with
[TurboTorrent][com.rarestardev.turbodownloader.torrent.TurboTorrent]: magnet links and .torrent
files with file selection, progress (bytes, speed, peers, seeds, ETA), pause/resume/cancel that
survive process death, a foreground notification, and saving into the public `Download` folder.

The native libtorrent engine is not bundled; add `org.libtorrent4j:libtorrent4j-android-<abi>`
for the ABIs your app ships.

# Package com.rarestardev.turbodownloader.torrent

Public API of the torrent module: `TurboTorrent`, `TorrentState`, `TorrentFile`,
`TorrentDownloadStatus`, `TorrentStateListener` and `MagnetLink`.
