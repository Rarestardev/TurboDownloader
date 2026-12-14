# Changelog

All notable changes to TurboDownloader are documented in this file. Versions match the git tags
and the JitPack version (`com.github.RareStarDev:TurboDownloader:<version>`). Entries for versions
older than 1.6.0 were not kept in the README; see the
[GitHub releases and tags](https://github.com/Rarestardev/TurboDownloader/releases) for those.

## Unreleased

Planned as 1.9.0, published first as the release candidate 1.9.0-rc1: the build
files already say 1.9.0-rc1, but nothing here is tagged or published yet. Source and binary compatible with 1.8.0 (only additions to the public API). See
[1.9.0-rc1 status / Known limitations](README.md#190-rc1-status--known-limitations) in the README for
what has and has not been verified.

### Added

- New optional module `turbodownloader-torrent` with `TurboTorrent`: downloads magnet links
  and `.torrent` files (file, `Uri`, bytes or URL) with libtorrent4j 2.1.0-39. It covers file
  selection, progress (bytes, speed, peers, seeds, ETA), pause/resume/cancel/remove, and resume
  data that survives process death and reboots. A foreground service shows per-torrent
  notifications, and finished files are saved to `Download/<subfolder>` through MediaStore
  (direct writes on Android 9 and lower). State is available as a `StateFlow` and a
  `TorrentStateListener`, and `MagnetLink.parse` is included. The libtorrent native libraries
  are opt-in, one artifact per ABI (about 13-16 MB per ABI); see the README. JitPack coordinate:
  `com.github.RareStarDev.TurboDownloader:turbodownloader-torrent`.
- Java support in the core library:
  - `CompletableFuture` variants of every suspend function (`startDownloadAsync`,
    `addToQueuesAsync`, `startDownloadsAsync`, `startDownloadsFromUrlsAsync`,
    `addAllToQueuesAsync`, `addAllToQueuesFromUrlsAsync`, `cancelAsync`).
  - `String`-id overloads `pause`, `resume` and `removeDownloadFile`.
  - Listener alternatives to flows: `DownloadStateListener` with
    `addDownloadStateListener`/`removeDownloadStateListener`, and `getDownloadStates()`.
  - `NotificationClickListener` with `setNotificationClickListener`.
  - `DownloadState.status` and `DownloadState.idValue` on the base class,
    `BatchItemResult.Accepted.idValue`, `BatchDownloadResult.idValues` and a one-argument
    `BatchDownloadItem(url)` constructor.
  - `@JvmOverloads` on `RetryPolicy`, `RetryPolicy.delayForRetry`,
    `Builder.enableSchedule` and the `DownloadSchedule` checks.
  - `@JvmStatic` on `RetryPolicy.NONE` (`RetryPolicy.getNONE()`). The `object` helpers
    (`FormatUtils`, `StoragePermissionChecker`, `OemBackgroundRestrictions`) stay
    non-static for binary compatibility; Java calls them through `INSTANCE`.
- Java unit tests and a Java instrumented download test for both modules. The sample app adds
  a torrent screen and a compiled `JavaUsageSample.java`.

### Fixed

- Remote size and validators are now read with `Accept-Encoding: identity`. Before, OkHttp asked
  for gzip on the HEAD request, so servers such as dl.google.com reported the compressed size
  and a different ETag than the ranged GETs. Downloads then showed a wrong total size and could
  fail with "Remote file changed" right after a pause/resume or a retry. Chunk requests also ask
  for identity encoding.
- Sample app: asks for `WRITE_EXTERNAL_STORAGE` on Android 9 and lower. Without it the file
  downloaded but could not be saved to `Download`.
- `removeDownloadFile(id, true)` (`DownloadManager.removeCompleted`) no longer throws a
  `ClassCastException` when the completed state has no file Uri: the record is removed, no file is
  deleted, and delete failures are logged instead of crashing the library coroutine.
- `startDownload(url)` and `addToQueues(url)` (and their Java `...Async` forms) without a file
  name used to save `file_<time>.<ext>`. The name is now taken from the `Content-Disposition`
  header (`filename*` RFC 5987 or `filename`) of the HEAD response, else the last path segment
  of the URL (percent-decoded, query and fragment removed). Illegal characters become `_`, the
  length is limited to 200, a missing extension is added from `Content-Type`, and
  `file_<time>` remains the last resort. Names you pass are unchanged and a name that already
  exists is still handled by MediaStore (`name (1).ext`). Public API unchanged; the helper is internal.

### Changed

- The library and sample compile against the stable Android 17 SDK (API 37.0) instead of a
  minor SDK level. `minSdk` and the sample's `targetSdk` are unchanged.
- `TorrentManager` and `TurboDownloader.enableTorrent` are deprecated. They never downloaded
  anything; the deprecation message points to `TurboTorrent` in the new torrent module. They
  will be removed in the next major version.
- `TurboDownloader.release()` also stops the listeners added with `addDownloadStateListener`.
- The core library declares its kotlinx-coroutines dependency explicitly (it was already
  pulled in through Room).
- With two published modules, JitPack serves each module as
  `com.github.RareStarDev.TurboDownloader:<module>`. The old
  `com.github.RareStarDev:TurboDownloader` coordinate keeps working and resolves to all modules
  (the torrent module brings no native code).
- The sample app enables core library desugaring for `java.time` on API 24-25.
- CI also runs Android lint.

### Documentation

- KDoc for every public declaration and a Dokka API reference
  (`./gradlew :turbodownloader:dokkaGenerate`), plus an optional manual workflow that
  publishes it to GitHub Pages.
- README: removed builder methods that do not exist (`setDir`, `setPermissionChecked`,
  `activity =`), fixed the quick start, and documented the storage permission below Android 10.
- Added `llms.txt`, `docs/PUBLISHING.md`, branch/commit conventions and a PR checklist in
  CONTRIBUTING.md, and more checks in the pull request template.

### Build

- Prepared Maven Central publishing with the vanniktech maven-publish plugin (POM metadata,
  sources and Dokka javadoc jars, signing only when keys are provided, planned group
  `io.github.rarestardev`) and an optional manual publish workflow. JitPack is unchanged:
  keep using `com.github.RareStarDev:TurboDownloader:<version>`.

### Tests

- New instrumented `PublicApiDownloadTest` (download to the `Download` root, to a Persian
  subfolder, and pause/resume), checked on Android 9 (API 28) and Android 17 (API 37).
- New unit test for the HEAD request encoding.

## 1.8.0

- Optional `destinationSubfolder` to save a download in a folder inside the public `Download`
  folder (for example `روناک فیلم/Silo`): new parameter of `startDownload`, `addToQueues` and
  `BatchDownloadItem`, plus `startDownloads(items / urls, destinationSubfolder)` and
  `addAllToQueues(items / urls, destinationSubfolder)` for one folder per batch. Without it the
  file is saved in the `Download` root as before. See
  [Save into a subfolder of Download](README.md#download-to-a-subfolder).
- The folder is stored per download (database v4 -> v5, new nullable `destinationSubfolder`
  column; existing rows keep the `Download` root), so queued and paused downloads still finish
  in it after the process is killed or the device restarts.
- Paths are cleaned (relative to `Download` only; absolute paths and `..` are rejected).
  When the folder cannot be created, the file is saved in the `Download` root and a warning is
  logged. No new permission.
- Inside one batch, repeated file names are now numbered per folder; the same name in two
  different folders is kept.
- Source and binary compatible with 1.7.0: the 1.7.0 signatures of `startDownload`,
  `addToQueues`, the `BatchDownloadItem` / `DownloadRequest` / `DownloadEntity` constructors and
  `MergeChunksHelper.mergeChunkToDownloads` are kept. Only the generated `copy(...)` of these
  data classes gained the new parameter.

## 1.7.0

- New batch API: `startDownloads(items)` and `addAllToQueues(items)` (also with plain URL lists).
  One network wait per batch, list order kept, per-link result (`BatchDownloadResult`), blank,
  malformed and duplicate links skipped, unique file names. See
  [Batch downloads](README.md#batch-downloads).
- The sample app accepts several links, one per line.

## 1.6.4

- The project is licensed under the Apache License, Version 2.0. See [LICENSE](LICENSE).

**Notifications**

- User-visible notification text no longer includes the library name. The foreground-service notification title is the host app's launcher label (or `turbo_notification_service_title` if the host sets a non-empty override). The body is the neutral `turbo_notification_service_text` ("Downloading…"). Defaults are English in `values/strings.xml`, with Persian translations in `values-fa`. The channel id is unchanged (`turbodownloader_channel`); the visible channel name and description are `turbo_notification_channel_name` and `turbo_notification_channel_description`, and are refreshed when the channel is re-created. Paused, completed, and failed titles are also string resources so hosts can override them.

**Sample app**

- The `:app` sample is now a dark Material 3 download manager: filter chips (All / Active / Queued / Completed / Failed), download cards with size, speed, and ETA, an add-URL sheet (start now or queue), a settings sheet for max concurrent downloads and notification permission, and the existing schedule screen plus battery-optimization helpers. Screenshots: [docs/screenshots](docs/screenshots).

**Scheduled downloads**

- A download interrupted mid-window by process death is now paused with `PauseReason.SCHEDULE` (not a manual pause) and resumes when that window is applied again. A download the user paused stays manual. No Room migration: the existing `pauseReason` column is used.
- Past-due windows: if the process comes back while the window is still open, work starts immediately (or after a short delay from boot). If the window has already ended, it is cleared, scheduling stays enabled, and nothing is started. A normal end alarm still pauses transfers and keeps the window until `clearSchedule()`.
- A scheduled start waits for a network with `NetworkMonitor`, the same way `startDownload` does.
- On Android 12+ the library checks `canScheduleExactAlarms()` and falls back to `setAndAllowWhileIdle` when exact alarms are not allowed. `exactAlarmAccess().settingsIntent` opens `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`. A `ForegroundServiceStartNotAllowedException` posts a tappable notification and is retried from `reconcileSchedule()` or after the exact-alarm permission changes (`ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`).
- Alarms are re-armed after `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, and `TIMEZONE_CHANGED`.
- Android 15+ `dataSync` timeout: `Service.onTimeout` pauses and saves transfers, shows a notification, and stops the service so the process is not killed. Opening the app (or tapping the notice) can resume them.
- `OemBackgroundRestrictions` and `TurboDownloader` helpers point the user to app settings and the battery-optimization list (MIUI Autostart has no public intent). Force-stop still cannot be worked around.
- Public API is backward compatible. New APIs: `isIgnoringBatteryOptimizations()`, `appDetailsSettingsIntent()`, `batteryOptimizationListIntent()`, and the existing `exactAlarmAccess()` / `hasNotificationPermission()`.

## 1.6.3

- The `1.6.3` tag was first created on `fc92062`, which does not include the notification-text fix. It was later moved onto `29e2e2f`. JitPack may still serve a cached build of the first `1.6.3`. Depend on `1.6.4` for the notification, scheduling, and sample-app changes.

## 1.6.2

**Fixed**

- Opening `chunk_downloads.db` no longer crashes hosts that still have database version 1 (TurboDownloader 1.2.1–1.2.3) or 2 (1.4.0). 1.6.1 only registered `MIGRATION_2_3` and `MIGRATION_3_4`, so Room failed with "A migration from 1 to 4 was required but not found." `MIGRATION_1_2` is now included: it rebuilds `downloads` so `status` is TEXT (`DownloadStatus` name), mapping any leftover integer ordinals (`0`..`6`). `MIGRATION_2_3` and `MIGRATION_3_4` are unchanged. Existing in-flight downloads are kept.
- Both internal database builders go through `DownloadDatabase.open()`, which also sets `fallbackToDestructiveMigration(true)` and `fallbackToDestructiveMigrationOnDowngrade(true)` as a last resort. This database only holds resumable chunk state; dropping it loses in-flight resume data, not finished files.
- JitPack no longer publishes two modules that differ only by case. `artifactId` is now `turbodownloader`, matching `include(":turbodownloader")`. Depend on `com.github.RareStarDev:TurboDownloader:1.6.2`.

**Migration notes**

- Hosts upgrading from 1.2.1 can keep unfinished downloads: Room applies 1 → 2 → 3 → 4. Hosts only change the dependency version, for example `turbodownloader = "1.6.2"` in `gradle/libs.versions.toml`.
- No API was removed.

## 1.6.0

**Fixed**

- A failed download no longer starts again from zero. The "full restart" retry that deleted the chunks and reset progress was removed. Every retry and resume continues from Room, the `.part` files and an HTTP `Range` request.
- One temp folder path, `filesDir/{downloadId}_tmp`, is now used everywhere. Before, cancel, release, failure cleanup and `removeDownloadFile` deleted the wrong folders (`filesDir/chunks_{id}`, `cacheDir/{id}_tmp`), so real temp data leaked, and failure cleanup could remove the wrong data.
- `.part` files and chunk rows are deleted only after a cancel or a successful merge. Merging no longer deletes a part before the whole file is written.
- A chunk is completed only when its full length is on disk. A short body is resumed instead of being accepted.
- Cancel waits for the transfer to stop and frees its concurrency slot.
- Coroutine cancellation is no longer counted as a download failure.
- A failed HEAD request (no route, DNS, TLS, cleartext blocked by the network security policy, a server that rejects HEAD) no longer crashes the host app from `startDownload`, and no longer throws from `addToQueues`. The download is saved with an unknown size, and the size, `ETag` and `Last-Modified` are looked up again when the transfer starts, inside the normal retry loop. If that keeps failing the download ends as `FAILED` with a Resume button. A malformed URL fails at once without retries.
- The chunk count is never larger than the file size, so a tiny file no longer gets empty chunks.
- `startDownload` no longer opens a TCP connection to `8.8.8.8:53` to test the connection. That host can be filtered, and then a start waited about 25 s and silently gave up while the device was online. It now reads the default network from `ConnectivityManager`: `NET_CAPABILITY_INTERNET` (and not suspended) is enough. `NET_CAPABILITY_VALIDATED` is not required, because Android validates through Google's captive-portal check, which is blocked on some networks (for example several Iranian ISPs), so a working connection can stay unvalidated. Without a network, `startDownload` waits for one with a `NetworkCallback` (up to 4 × 5 s, `onRetry` before each wait) and starts the moment it appears; otherwise it calls `onInternetFailed()` and returns `null`.

**Added**

- `206` check on resumed requests, `ETag`/`Last-Modified` storage and an `If-Range` header. See [Retries and resuming](README.md#retry-and-resume-behavior).
- `RetryPolicy` with exponential backoff, cap and jitter, set with `Builder.setRetryPolicy(...)`. Default: 5 attempts, 2s → 60s, ±20%.
- `RangeNotSupportedException` and `RemoteFileChangedException` (both `NonRetryableDownloadException`).
- Recovery after process death: downloads left `RUNNING` become `PAUSED`, ready to resume.
- Notifications: Cancel on running and paused downloads, and Resume and Cancel on failed downloads. Labels are string resources.
- Running notification shows downloaded size / total size • speed (plus time left). Paused shows percent • downloaded / total. Unknown total sizes are handled. Updates are limited to about one per second.
- `TurboDownloader.isNetworkAvailable()`: the same `ConnectivityManager` check, for host apps. The library manifest now declares `ACCESS_NETWORK_STATE` (a normal permission, granted at install).
- `FormatUtils.formatBytes`, `formatBytesPerSecond` and `formatProgressBytes`, and a smoothed `SpeedCalculator` (EMA) behind `DownloadProgress.speedBytesPerSec` and `remainingTimeMillis`.

**Migration notes**

- Room database `chunk_downloads.db` goes from version 3 to 4 with `MIGRATION_3_4`, which adds the nullable `etag` and `lastModified` columns to `downloads`. Existing downloads are kept. No destructive fallback is used. Both internal database builders register `DownloadDatabase.ALL_MIGRATIONS`.
- No API was removed. `Builder.setRetryPolicy` is optional. Host apps only change the dependency version, for example `turbodownloader = "1.6.0"` in `gradle/libs.versions.toml`.
- Behavior changes: automatic retries default to 5 attempts (was 3) and resume instead of restarting. A download that was running when the process was killed comes back paused and is not restarted by a schedule window.
