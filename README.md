# TurboDownloader

<p align="center">
  <img src="docs/images/social-preview.png" alt="TurboDownloader - high-performance Android download manager library" width="100%">
</p>

<p align="center">
  <strong>A resumable, multi-threaded download manager for Android.</strong><br/>
  Built with Kotlin for reliable downloads, persistent queues, and straightforward integration.
</p>

<p align="center">
  <a href="https://jitpack.io/#Rarestardev/TurboDownloader"><img src="https://jitpack.io/v/Rarestardev/TurboDownloader.svg" alt="JitPack"></a>
  <a href="https://github.com/Rarestardev/TurboDownloader/actions/workflows/android-ci.yml"><img src="https://github.com/Rarestardev/TurboDownloader/actions/workflows/android-ci.yml/badge.svg?branch=master" alt="Android CI"></a>
  <a href="https://www.apache.org/licenses/LICENSE-2.0"><img src="https://img.shields.io/badge/License-Apache--2.0-blue.svg" alt="Apache 2.0"></a>
  <img src="https://img.shields.io/badge/minSdk-24-brightgreen.svg" alt="minSdk 24">
  <img src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF.svg?logo=kotlin&logoColor=white" alt="Kotlin 2.4.21">
</p>

TurboDownloader is an Android download manager library that helps applications download files in parallel, manage download queues, recover interrupted transfers, and observe progress. It includes a foreground service, persistent download state, notifications, retry handling, batch operations, and optional one-time scheduling.

> **Release candidate:** the 1.9.0 features (the optional torrent module and the Java-friendly API) are
> available as **1.9.0-rc1**, which is not released yet. The latest stable release is still **1.8.0**.
> See [1.9.0-rc1 status / Known limitations](#190-rc1-status--known-limitations).

## 1.9.0-rc1 status / Known limitations

1.9.0-rc1 is a release candidate for 1.9.0. It adds the optional
[`turbodownloader-torrent`](#torrent-downloads) module (`TurboTorrent`, powered by libtorrent4j, with the
native libraries opt-in per ABI) and the [Java-friendly API](#java-usage) (`CompletableFuture` methods,
listener callbacks and `String` ids). **1.8.0 remains the latest stable release.**

**Tested**

- Unit tests: core 138, torrent module 22, sample app 8. All pass.
- Android lint: 0 errors.
- Torrent downloads verified with a local swarm (a seeder and a leecher running on the device) on
  Android 17 (API 37) and Android 9 (API 28): 7 tests passed, 1 skipped.
- Java interop verified by compiling and running `JavaUsageSample.java` and the Java tests.
- Binary compatible with 1.8.0: no public members removed, 68 additions.
- JitPack coordinates: the JitPack build of the `1.9.0-rc1` tag succeeded, and both module
  coordinates resolve with Gradle:
  `com.github.RareStarDev.TurboDownloader:turbodownloader:1.9.0-rc1` (core) and
  `com.github.RareStarDev.TurboDownloader:turbodownloader-torrent:1.9.0-rc1` (torrent). The legacy
  coordinate `com.github.RareStarDev:TurboDownloader:1.9.0-rc1` still resolves and pulls in both
  modules (see [Installation](#installation)).

**Not yet verified**

- **Public internet torrents:** downloading from real public swarms over the internet has still not
  been verified. An attempt with a small public-domain Internet Archive torrent (it lists web seeds)
  on an Android 17 emulator transferred 0 bytes in 240 s: the archive.org tracker port was not
  reachable from the test network and no web-seed data arrived. A second attempt with a public magnet
  link was stopped before it finished, so that result is unknown. The engine logic is the same one
  that passed with the local swarm. The opt-in test is
  `TorrentInternetSmokeTest` (`-e torrentInternet true`, optional `-e torrentUrl <url or magnet>`,
  `-e torrentComplete true`); it is skipped by default. If you try a public magnet link or
  `.torrent` file, please report the result in a
  [GitHub issue](https://github.com/Rarestardev/TurboDownloader/issues).

**Fixed after 1.9.0-rc1 (unreleased)**

- `removeDownloadFile(id, true)` no longer crashes when the completed download has no file Uri;
  the record is removed and nothing is deleted.
- `startDownload(url)` and `addToQueues(url)` without a file name now save the file under a real
  name: the `Content-Disposition` file name, else the last path segment of the URL
  (percent-decoded, no query), with an extension from `Content-Type` when it has none, instead of
  `file_<time>`. Verified on an Android 17 emulator against a local HTTP server.
- The 58 MB pause/resume test on API 37 passed in the latest run (it only timed out earlier because
  of a slow network).

Feedback on any of these points is welcome in
[GitHub issues](https://github.com/Rarestardev/TurboDownloader/issues).

## Table of contents

- [1.9.0-rc1 status / Known limitations](#190-rc1-status--known-limitations)
- [Highlights](#highlights)
- [Comparison](#comparison)
- [Architecture](#architecture)
- [Demo](#demo)
- [Requirements](#requirements)
- [Installation](#installation)
- [Quick start](#quick-start)
- [Observe download state](#observe-download-state)
- [API reference](#api-reference)
- [Batch downloads](#batch-downloads)
- [Download to a subfolder](#download-to-a-subfolder)
- [Retry and resume behavior](#retry-and-resume-behavior)
- [Builder options](#builder-options)
- [Scheduled downloads](#scheduled-downloads)
- [Notifications](#notifications)
- [Torrent downloads](#torrent-downloads)
- [Java usage](#java-usage)
- [Sample app](#sample-app)
- [Build and test](#build-and-test)
- [Changelog](#changelog)
- [Roadmap](#roadmap)
- [Contributing and support](#contributing-and-support)
- [Used by](#used-by)
- [License](#license)
- [Author](#author)

## Highlights

- **Multi-threaded transfers** — split a file into chunks and download them concurrently.
- **Resumable downloads** — continue from saved chunk data instead of restarting from zero.
- **Persistent queue** — download metadata and chunk progress are stored with Room.
- **Batch API** — submit multiple URLs with per-item results and configurable file concurrency.
- **Lifecycle controls** — pause, resume, cancel, and observe downloads.
- **Foreground notifications** — progress, speed, ETA, and notification actions.
- **Retry handling** — exponential backoff with jitter for retryable failures.
- **Process recovery** — transfers interrupted by process death are restored as paused.
- **Optional scheduler** — define a one-time download window.
- **Custom destinations** — save files in subfolders of the public Download directory.
- **Kotlin-first Builder API** — configure the manager with a small setup surface.
- **Java-friendly** — `CompletableFuture` methods, listener callbacks and `String` ids for Java apps (since 1.9.0, release candidate 1.9.0-rc1).
- **Torrent downloads** — magnet links and `.torrent` files through the optional `turbodownloader-torrent` module (since 1.9.0, release candidate 1.9.0-rc1).

## Comparison

The table below compares TurboDownloader with Android's built-in `DownloadManager` system service and three open-source Android download manager libraries: Fetch, PRDownloader, and Ketch. Each cell is based on that project's own documentation or source code. ✅ means supported, ❌ means not supported or not documented, and ⚠️ Partial means supported with the limitation described in the footnote.

| Feature | TurboDownloader | Android `DownloadManager` | [Fetch](https://github.com/tonyofrancis/Fetch) | [PRDownloader](https://github.com/MindorksOpenSource/PRDownloader) | [Ketch](https://github.com/khushpanchal/Ketch) |
|---|---|---|---|---|---|
| Language | Kotlin (Java-friendly API since 1.9.0) | Platform API (Java/Kotlin) | Kotlin | Java | Kotlin |
| Multi-connection (chunked) download of one file | ✅ <sup>1</sup> | ❌ | ⚠️ Partial <sup>2</sup> | ❌ | ❌ |
| Pause and resume | ✅ | ❌ <sup>3</sup> | ✅ | ✅ | ✅ |
| Resume after app restart or process death | ✅ <sup>4</sup> | ✅ <sup>5</sup> | ✅ <sup>6</sup> | ⚠️ Partial <sup>7</sup> | ✅ <sup>8</sup> |
| Automatic retry on failure | ✅ | ✅ | ⚠️ Partial <sup>9</sup> | ❌ | ❌ <sup>10</sup> |
| Queue with a configurable concurrency limit | ✅ (1–5 files) | ❌ <sup>11</sup> | ✅ | ⚠️ Partial <sup>11</sup> | ❌ <sup>11</sup> |
| Batch download API | ✅ | ❌ | ✅ | ❌ | ❌ |
| Torrent (magnet / `.torrent`) | ✅ (optional module, since 1.9.0) | ❌ | ❌ | ❌ | ❌ |
| Scheduled downloads | ✅ <sup>12</sup> | ❌ | ❌ | ❌ | ❌ |
| Notifications | ✅ | ✅ (system) | ⚠️ Partial <sup>13</sup> | ❌ | ⚠️ Partial <sup>13</sup> |
| Foreground service | ✅ | System-managed | ❌ | ❌ | ✅ (via WorkManager) |
| Saves to public `Download`, including a custom subfolder | ✅ <sup>14</sup> | ✅ <sup>15</sup> | ⚠️ Partial <sup>16</sup> | ❌ <sup>17</sup> | ❌ <sup>17</sup> |
| Progress observation | Kotlin `Flow` or listener | Polling with `query()` | Listener callbacks <sup>18</sup> | Listener callbacks | Kotlin `Flow` |
| Minimum SDK | 24 | 9 | 23 (since 3.5.0) | 14 | 21 |
| License | Apache-2.0 | Part of Android | Apache-2.0 | Apache-2.0 | Apache-2.0 |
| Distribution | JitPack | Built into Android | JitPack | JitPack | JitPack |
| Latest release | 1.8.0 (Dec 8, 2026) | Updated with Android | 3.5.3 (Dec 13, 2026) <sup>19</sup> | 1.0.2 (Mar 5, 2025) | 2.0.6 (Jan 10, 2026) |

1. `setThread(count)` sets 1–16 chunks per file (default 4). `setAutoThreading(enabled)` turns automatic chunk selection on or off.
2. Fetch can split one file into slices that download in parallel, but only if the app configures its downloader with `Downloader.FileDownloaderType.PARALLEL`. The default is `SEQUENTIAL`.
3. The public `DownloadManager` API has `enqueue`, `query`, and `remove`, but no pause or resume methods for apps.
4. Download records and chunk progress are stored in Room. After process death, an interrupted download is restored as paused and can be resumed. With an enabled schedule window, the boot receiver re-arms the window after a reboot and downloads paused by the schedule can continue when it opens.
5. The documentation states that `DownloadManager` retries downloads after failures, connectivity changes, and system reboots.
6. Fetch stores downloads in a Room database. On startup it puts downloads that were in progress back in the queue, and it starts processing automatically by default (`autoStart`).
7. Resume after the app is killed works only when the database is enabled with `PRDownloaderConfig.Builder.setDatabaseEnabled(true)`. It is disabled by default.
8. Ketch runs downloads as WorkManager jobs, which WorkManager persists and reschedules. Its README says Ketch "guarantees the download irrespective of application state".
9. Fetch retries a download when the network comes back (`retryOnNetworkGain`, on by default). Automatic retries after other failures are off by default (`autoRetryMaxAttempts` is 0) and must be enabled per request or globally.
10. Ketch provides a manual `retry(id)` API, but it does not retry failed downloads automatically.
11. These options offer no documented setting for how many files download at the same time. PRDownloader runs downloads on a thread pool sized from the number of CPU cores. Ketch leaves concurrency to WorkManager. `DownloadManager` is managed by the system.
12. TurboDownloader supports an optional one-time download window (a start and end time). It does not repeat.
13. Notifications are optional and off unless the app enables them: Fetch through `FetchConfiguration.Builder.setNotificationManager(...)`, and Ketch through `NotificationConfig(enabled = true)`.
14. On Android 10 and later, files are written to the public `Download` directory through `MediaStore`, with an optional relative subfolder (`destinationSubfolder`). On Android 9 and earlier, folders are created under the public Downloads directory.
15. `Request.setDestinationInExternalPublicDir(dirType, subPath)` saves to a public directory such as `Download`, and `subPath` can include subfolders.
16. Fetch writes to the file path or `content://` URI that the app passes in the request. To save to public storage on Android 10 and later, the app creates the MediaStore or Storage Access Framework entry itself and passes its URI.
17. The app passes a directory path, and the library writes the file there directly. There is no built-in MediaStore integration.
18. Fetch also offers RxJava 2 streams through the optional `fetch2rx` module.
19. 3.5.3 is the latest Git tag. The newest release listed on the GitHub Releases page is 3.4.1 (Dec 3, 2024).

Last checked: December 2026. Sources: [Android `DownloadManager` reference](https://developer.android.com/reference/android/app/DownloadManager), [Fetch](https://github.com/tonyofrancis/Fetch), [PRDownloader](https://github.com/MindorksOpenSource/PRDownloader), and [Ketch](https://github.com/khushpanchal/Ketch). Libraries change over time, so check each project for its current features.

## Architecture

TurboDownloader separates the public integration API, download orchestration, transfer engine, persistence, and Android background execution. The diagram below shows the main path for a typical file download.

```mermaid
flowchart TD
    A["Host Android App"] --> B["TurboDownloader API / Builder"]
    B --> C["ChunkDownloadApi"]
    C --> D["DownloadManager"]
    D --> E["Room: DownloadDao"]
    D --> F["ConcurrentTransferGate"]
    F --> G["ChunkDownloader"]
    G --> H["OkHttp"]
    G --> I["Parallel byte-range chunks"]
    I --> J["Temporary .part files"]
    J --> K["MergeChunksHelper"]
    K --> L["Final file in Download directory"]
    D --> M["StateFlow: DownloadState"]
    M --> A
    D --> N["DownloadService"]
    N --> O["Android notifications"]
    P["Schedule receivers / scheduler"] --> D
```

### Main components

| Component | Responsibility |
|---|---|
| `TurboDownloader` | Public Kotlin API and Builder. Accepts download requests and exposes controls, configuration, and observable state. |
| `ChunkDownloadApi` | Provides the shared API/manager access used by the public facade. |
| `DownloadManager` | Coordinates the queue, transfer jobs, pause/resume/cancel operations, retry behavior, scheduling gates, and published state. |
| `ConcurrentTransferGate` | Limits how many files are actively transferring at the same time. |
| `ChunkDownloader` | Retrieves remote file metadata, creates byte ranges, downloads chunks concurrently, validates responses, and triggers the merge. |
| `DownloadDao` / Room | Persists download records, chunk progress, status, destination, and remote validators. |
| `DownloadService` | Runs the Android background execution path and publishes download notifications. |
| `DownloadScheduler` | Coordinates the optional one-time download window and its Android alarm/receiver integration. |

### Two levels of concurrency

TurboDownloader controls concurrency at two different levels:

1. **File concurrency** — `maxConcurrentDownloads` is enforced by `ConcurrentTransferGate`. It determines how many separate files can transfer at once (currently 1–5).
2. **Chunk concurrency** — `setThread(count)` determines how many byte-range chunks are requested concurrently for an individual file.

For example, with two active files and eight chunks per file, the manager can run up to two file transfers, while each transfer coordinates its own chunk coroutines. The actual number of simultaneous network requests is also affected by the remaining chunks, server behavior, and available resources.

### How a download moves through the system

1. The host app submits a URL through the public `TurboDownloader` API.
2. The manager validates and admits the request, then stores its download record in Room.
3. The transfer gate decides when the file may start, considering the configured file-concurrency limit and optional schedule window.
4. `ChunkDownloader` obtains remote metadata and divides a known file size into byte ranges.
5. Chunk requests run on IO dispatchers using OkHttp. Each chunk writes to its own temporary `.part` file.
6. Chunk progress is persisted in Room. The remote `ETag` / `Last-Modified` validators are used with range requests when resuming, where supported by the server.
7. Once all chunks are complete, `MergeChunksHelper` combines them into the destination file. Temporary parts are removed only after a successful merge.
8. The manager publishes state changes through `StateFlow`; the service uses those updates to maintain Android notifications, while the host app can collect them for its UI.

### Pause, retry, and process recovery

- **Pause:** active transfer jobs are stopped without deleting saved chunk data. The download remains resumable.
- **Retry:** retryable failures follow the configured retry policy. Existing chunk data is retained so a retry can continue from saved progress.
- **Resume validation:** range responses are checked before appending data. Stored validators help detect when the remote file has changed.
- **Process recovery:** when the manager is recreated, downloads that were marked as running by the previous process are recovered as paused. The app can then resume them.
- **Cancel:** the manager cancels the transfer and removes the associated temporary data according to the cancellation flow.

### Design notes

- Room is the source of persisted download and chunk metadata; temporary chunk files hold the actual partial bytes.
- `StateFlow` provides a reactive snapshot of the manager's in-memory download states.
- The Android service owns notification presentation and background execution integration; the library's manager owns transfer coordination.
- Scheduling is an optional gate around queued work. It does not replace the transfer engine or the file/chunk concurrency controls.

## Demo

The sample app included in `:app` is a dark Material 3 download manager. These screenshots are from a running Android emulator with real transfers.

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/01-empty.png" width="220" alt="Empty download list"><br/><sub>Download list</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/02-add-download.png" width="220" alt="Add download screen"><br/><sub>Add a download</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/03-active.png" width="220" alt="Active downloads"><br/><sub>Active transfers</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/04-completed.png" width="220" alt="Completed download"><br/><sub>Completed</sub></td>
    <td align="center"><img src="docs/screenshots/05-schedule.png" width="220" alt="Download schedule"><br/><sub>Schedule</sub></td>
    <td align="center"><img src="docs/screenshots/06-schedule-permissions.png" width="220" alt="Schedule permissions"><br/><sub>Schedule permissions</sub></td>
  </tr>
</table>

## Requirements

- Android 7.0 (API 24) or later (on Android 9 and lower the host app must request `WRITE_EXTERNAL_STORAGE`, see [Quick start](#quick-start))
- Kotlin or Java (Java 8+ language level; `CompletableFuture` needs API 24, which is the minimum anyway)
- AndroidX / Jetpack
- JDK 17 to build this repository

## Installation

### 1. Add JitPack

In your settings-level `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}
```

### 2. Add the dependency

Replace `LatestVersion` with the version shown on the [JitPack badge](https://jitpack.io/#Rarestardev/TurboDownloader) at the top of this page.

Since 1.9.0 the repository publishes two modules, and JitPack serves each one as
`com.github.RareStarDev.TurboDownloader:<module>:<version>`. For the core library (HTTP downloads
only), use `com.github.RareStarDev.TurboDownloader:turbodownloader`.

Kotlin DSL, in your module-level `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.RareStarDev.TurboDownloader:turbodownloader:LatestVersion")
}
```

Groovy, in your module-level `build.gradle`:

```groovy
dependencies {
    implementation 'com.github.RareStarDev.TurboDownloader:turbodownloader:LatestVersion'
}
```

Version catalog (`gradle/libs.versions.toml`):

```toml
[versions]
turbodownloader = "LatestVersion"

[libraries]
turbodownloader = { module = "com.github.RareStarDev.TurboDownloader:turbodownloader", version.ref = "turbodownloader" }
```

> **Legacy coordinate:** `com.github.RareStarDev:TurboDownloader:LatestVersion` still works, but since
> 1.9.0 it pulls in **both** modules: the core library plus the torrent module (its Java code,
> without the native libtorrent libraries). Apps that do not need torrents, such as apps upgrading
> from 1.8.0, should switch to the core coordinate above. Versions up to 1.8.0 are published only
> under the legacy coordinate, for example `com.github.RareStarDev:TurboDownloader:1.8.0`.
> For torrents, see [Torrent downloads](#torrent-downloads).

## Quick start

Code examples show Kotlin by default. Open the **☕ Java** block under an example to see the same step in Java.

Create an instance of TurboDownloader:

```kotlin
val downloader = TurboDownloader.Builder(context)
    .setThread(8)
    .setShowFormatter(true)
    .build()
```

<details>
<summary><b>☕ Java</b></summary>

```java
TurboDownloader downloader = new TurboDownloader.Builder(context)
        .setThread(8)
        .setShowFormatter(true)
        .build();
```

</details>

Files are always saved in the public `Download` folder (optionally in a subfolder, see [Download to a subfolder](#download-to-a-subfolder)); there is no option to choose another directory.

Start a download from a coroutine (`startDownload` is a suspending function and returns `null` when no network appeared in time):

```kotlin
lifecycleScope.launch {
    val downloadId = downloader.startDownload(
        url = "https://example.com/video.mp4",
        fileName = "video.mp4"
    )
}
```

<details>
<summary><b>☕ Java</b></summary>

```java
// startDownloadAsync completes with the id string, or null when no network appeared in time.
// Its callbacks do not necessarily run on the main thread.
downloader.startDownloadAsync("https://example.com/video.mp4", "video.mp4")
        .thenAccept(downloadId -> {
            if (downloadId == null) {
                Log.d("App", "no network");
            } else {
                Log.d("App", "started " + downloadId);
            }
        })
        .exceptionally(error -> {
            Log.e("App", "start failed", error);
            return null;
        });
```

</details>

> **Android 9 and lower (API 24–28):** the file is written with the `WRITE_EXTERNAL_STORAGE` permission, which the library declares but cannot request. Ask for it at runtime before downloading, for example with `ActivityCompat.requestPermissions`, and check it with `StoragePermissionChecker.hasStoragePermission(context)`. Without it the transfer finishes but the file cannot be saved; the download fails with a clear error and `resume(id)` saves it after the permission is granted, without downloading again. Android 10 and later need no storage permission.

Control it using its ID:

```kotlin
downloader.pause(downloadId)
downloader.resume(downloadId)
downloader.cancel(downloadId)
```

<details>
<summary><b>☕ Java</b></summary>

```java
downloader.pause(downloadId);
downloader.resume(downloadId);
downloader.cancelAsync(downloadId).thenRun(() -> Log.d("App", "cancelled " + downloadId));
```

</details>

When the manager is no longer needed, release its resources:

```kotlin
downloader.release()
```

<details>
<summary><b>☕ Java</b></summary>

```java
downloader.release();
```

</details>

> Keep the TurboDownloader instance available for as long as your screen or download-management component needs to interact with it. Persisted download records remain in the library database.

## Observe download state

The library exposes download updates as a Flow:

```kotlin
lifecycleScope.launch {
    downloader.downloadState().collect { states ->
        // Update your UI with the latest download states.
    }
}
```

<details>
<summary><b>☕ Java</b></summary>

```java
// Called on the main thread right away and on every change.
DownloadStateListener listener = states -> {
    // Update your UI with the latest download states.
};
downloader.addDownloadStateListener(listener);

// Later, when it is no longer needed:
downloader.removeDownloadStateListener(listener);
```

</details>

Available states include:

| State | Meaning |
|---|---|
| `Queued` | Waiting to be started |
| `Running` | Currently downloading |
| `Paused` | Paused by the user or manager |
| `Completed` | File transfer completed |
| `Failed` | Transfer failed |
| `Cancelled` | Transfer was cancelled |

Collect the Flow with a lifecycle-aware approach appropriate for your UI (for example, `repeatOnLifecycle` in a View-based screen).

## API reference

This section summarizes the public integration points exposed by `TurboDownloader`. The examples use Kotlin.

### Create and configure

Create one manager with the Builder. The default chunk count is 4; values must be between 1 and 16.

```kotlin
val downloader = TurboDownloader.Builder(context)
    .setThread(8)                    // chunks per file
    .setAutoThreading(false)
    .setShowFormatter(true)
    .setRetryPolicy(RetryPolicy())  // default retry policy
    .build()
```

<details>
<summary><b>☕ Java</b></summary>

```java
TurboDownloader downloader = new TurboDownloader.Builder(context)
        .setThread(8)                    // chunks per file
        .setAutoThreading(false)
        .setShowFormatter(true)
        .setRetryPolicy(new RetryPolicy())  // default retry policy
        .build();
```

</details>

| Builder method | Purpose |
|---|---|
| `setThread(count)` | Sets the chunk count for each file (1–16). |
| `setAutoThreading(enabled)` | Enables or disables automatic thread selection. |
| `setShowFormatter(enabled)` | Controls formatted speed and ETA values. |
| `setRetryPolicy(policy)` | Sets the retry policy; use `RetryPolicy.NONE` to disable automatic retries. |
| `enableSchedule(enabled)` | Optionally overrides the persisted scheduling-enabled setting when building. |
| `build()` | Creates the downloader; throws `IllegalArgumentException` when the chunk count is not 1–16. |

### Single downloads and queue controls

| API | Description |
|---|---|
| `startDownload(url, fileName?, destinationSubfolder?)` | Starts a download and returns a nullable `DownloadId`. It waits briefly for a usable network before enqueueing. |
| `addToQueues(url, fileName?, destinationSubfolder?)` | Saves a download as queued without starting it; returns its `DownloadId`. |
| `pause(id)` | Pauses an active download. |
| `resume(id)` | Starts or continues a paused, queued, or failed download. |
| `cancel(id)` | Cancels a download. |
| `removeDownloadFile(id, withFile)` | Removes a completed download record and optionally its file. |
| `downloadState()` | Exposes the current observable download-state stream. |
| `getAllDownloads()` | Returns the stored download records. |
| `queuedListDownload()` | Returns the queued download list. |
| `release()` | Releases this manager instance's resources when it is no longer needed. |
| `maxConcurrentDownloads` | How many files transfer at the same time (1–5, default 1). |
| `formatSpeed(bytesPerSec)` / `formatEta(seconds)` | Readable speed and remaining time when `setShowFormatter(true)` was used; raw numbers otherwise. |

`startDownload`, `addToQueues`, `cancel`, and the batch submission methods are suspending functions and must be called from a coroutine.

### Batch downloads

Use `BatchDownloadItem` when you need to supply a custom file name or destination for each item.

```kotlin
val batch = listOf(
    BatchDownloadItem(
        url = "https://example.com/episode-01.mp4",
        fileName = "episode-01.mp4",
        destinationSubfolder = "My Series/Season 1"
    ),
    BatchDownloadItem(
        url = "https://example.com/episode-02.mp4"
    )
)

lifecycleScope.launch {
    val result = downloader.startDownloads(batch)

    result.accepted.forEach { item ->
        Log.d("Downloads", "Accepted ${item.fileName}: ${item.id.value}")
    }

    result.rejected.forEach { item ->
        Log.w("Downloads", "Rejected ${item.url}: ${item.reason}")
    }
}
```

<details>
<summary><b>☕ Java</b></summary>

```java
List<BatchDownloadItem> batch = Arrays.asList(
        new BatchDownloadItem(
                "https://example.com/episode-01.mp4",
                "episode-01.mp4",
                "My Series/Season 1"),
        new BatchDownloadItem("https://example.com/episode-02.mp4")
);

downloader.startDownloadsAsync(batch)
        .thenAccept(result -> {
            for (BatchItemResult.Accepted item : result.getAccepted()) {
                Log.d("Downloads", "Accepted " + item.getFileName() + ": " + item.getIdValue());
            }
            for (BatchItemResult.Rejected item : result.getRejected()) {
                Log.w("Downloads", "Rejected " + item.getUrl() + ": " + item.getReason());
            }
        });
```

</details>

| API / type | Description |
|---|---|
| `startDownloads(items)` | Submits a batch and starts accepted items. |
| `startDownloads(urls)` | Batch overload for a list of URL strings. |
| `addAllToQueues(items)` | Saves accepted batch items without starting them. |
| `addAllToQueues(urls)` | Queue-only overload for URL strings. |
| `BatchDownloadResult.accepted` | Accepted items, in input order. |
| `BatchDownloadResult.rejected` | Rejected items and their reasons. |
| `BatchDownloadResult.ids` | IDs for accepted items, in input order. |
| `BatchDownloadResult.allAccepted` | True when no item was rejected. |

A batch can also receive a shared `destinationSubfolder`; an item's own non-blank destination takes precedence. `maxConcurrentDownloads` controls simultaneous file transfers (1–5), while `setThread(count)` controls chunks within each file.

Possible rejection reasons are `BLANK_URL`, `INVALID_URL`, `DUPLICATE_URL`, `NO_NETWORK`, and `STORAGE_ERROR`.

### Download states and progress

Collect `downloadState()` to observe state changes. Handle the sealed `DownloadState` variants:

| Variant | Useful data |
|---|---|
| `Idle` | No active download state. |
| `Queued` | `id` |
| `Running` | `id`, `progress` |
| `Paused` | `id`, `progress` |
| `Completed` | `id`, `fileUri` |
| `Failed` | `id`, `error` |
| `Cancelled` | `id` |

For running and paused items, `DownloadProgress` provides `totalBytes`, `downloadBytes`, `speedBytesPerSec`, `remainingTimeMillis`, `status`, and the calculated `percent`.

### Scheduling

Scheduling is optional and disabled by default unless an existing persisted setting or Builder override enables it.

| API / property | Description |
|---|---|
| `scheduleEnabled` | Enables or disables enforcement of the saved schedule. |
| `setSchedule(DownloadSchedule(startAtMillis, endAtMillis))` | Saves a one-time download window. |
| `currentSchedule()` | Reads the saved schedule. |
| `clearSchedule()` | Removes the saved schedule. |
| `reconcileSchedule()` | Restores/re-arms the saved schedule; call on startup when scheduling is enabled. |
| `lastScheduleSignal()` | Reads the most recent schedule signal record. |
| `exactAlarmAccess()` | Checks exact-alarm access information for Android scheduling. |

The schedule uses epoch milliseconds and does not repeat automatically. See [Scheduled downloads](#scheduled-downloads) for lifecycle and Android-version details.

### Listeners and platform checks

- `setNetworkConnectionListener(listener)`: receives callbacks while a start operation waits for network availability, when the network becomes available, or when the wait fails.
- `setNotificationListener(listener)`: receives notification-click callbacks through `DownloadNotificationListener.onNotificationClick(downloadId)`.
- `setNotificationClickListener(listener)` (since 1.9.0): the same with a `String` id; a functional interface usable from Java.
- `addDownloadStateListener(listener[, executor])` / `removeDownloadStateListener(listener)` (since 1.9.0): listener alternative to `downloadState()`; see [Java usage](#java-usage).
- `isNetworkAvailable()`: checks whether Android reports a usable default network with internet capability.
- `hasNotificationPermission()`: checks whether notifications may be posted.
- `isIgnoringBatteryOptimizations()`: checks the app's battery-optimization exemption status.
- `appDetailsSettingsIntent()` and `batteryOptimizationListIntent()`: provide system settings intents for background-restriction guidance.

## Batch downloads

Use `startDownloads(...)` to submit multiple files in one operation. Each accepted item gets its own ID, progress, notification, and pause/resume/cancel controls.

```kotlin
// At most two files transfer at the same time (1..5).
downloader.maxConcurrentDownloads = 2

val items = (1..10).map { episode ->
    val name = "S01E%02d.mkv".format(episode)

    BatchDownloadItem(
        url = "https://cdn.example.com/season-1/$name",
        fileName = name
    )
}

lifecycleScope.launch {
    val result = downloader.startDownloads(items)

    result.items.forEach { item ->
        when (item) {
            is BatchItemResult.Accepted ->
                Log.d("Downloads", "Accepted: ${item.id}")

            is BatchItemResult.Rejected ->
                Log.w("Downloads", "Rejected: ${item.url} — ${item.reason}")
        }
    }
}
```

<details>
<summary><b>☕ Java</b></summary>

```java
// At most two files transfer at the same time (1..5).
downloader.setMaxConcurrentDownloads(2);

List<BatchDownloadItem> items = new ArrayList<>();
for (int episode = 1; episode <= 10; episode++) {
    String name = String.format(Locale.US, "S01E%02d.mkv", episode);
    items.add(new BatchDownloadItem("https://cdn.example.com/season-1/" + name, name, null));
}

downloader.startDownloadsAsync(items)
        .thenAccept(result -> {
            for (BatchItemResult item : result.getItems()) {
                if (item instanceof BatchItemResult.Accepted) {
                    BatchItemResult.Accepted accepted = (BatchItemResult.Accepted) item;
                    Log.d("Downloads", "Accepted: " + accepted.getIdValue());
                } else if (item instanceof BatchItemResult.Rejected) {
                    BatchItemResult.Rejected rejected = (BatchItemResult.Rejected) item;
                    Log.w("Downloads", "Rejected: " + rejected.getUrl() + " - " + rejected.getReason());
                }
            }
        });
```

</details>

Plain URL lists are supported too:

```kotlin
val result = downloader.startDownloads(
    listOf(
        "https://cdn.example.com/video-1.mp4",
        "https://cdn.example.com/video-2.mp4"
    )
)
```

<details>
<summary><b>☕ Java</b></summary>

```java
downloader.startDownloadsFromUrlsAsync(Arrays.asList(
                "https://cdn.example.com/video-1.mp4",
                "https://cdn.example.com/video-2.mp4"))
        .thenAccept(result -> Log.d("Downloads", "batch ids " + result.getIdValues()));
```

</details>

To add items without starting them, use `addAllToQueues(...)`. A queued item can later be started with `resume(id)`, or by an enabled schedule when its window opens.

**Batch behavior**

- Input order is preserved when items are admitted.
- `maxConcurrentDownloads` controls how many files transfer simultaneously; it accepts values from 1 to 5.
- `setThread(...)` controls chunk concurrency within each individual file. It is separate from file concurrency.
- Blank, malformed, non-HTTP(S), and duplicate URLs are rejected individually; valid items can still proceed.
- A failure in one item does not stop the rest of the batch.
- Duplicate file names within the same destination folder are made unique.

## Download to a subfolder

Since 1.8.0, you can optionally save a file inside a subfolder of the public `Download` directory:

```kotlin
downloader.startDownload(
    url = "https://cdn.example.com/series/episode-01.mkv",
    fileName = "episode-01.mkv",
    destinationSubfolder = "My Series/Season 1"
)
```

<details>
<summary><b>☕ Java</b></summary>

```java
downloader.startDownloadAsync(
        "https://cdn.example.com/series/episode-01.mkv",
        "episode-01.mkv",
        "My Series/Season 1");
```

</details>

The resulting location is similar to:

```text
Download/
└── My Series/
    └── Season 1/
        └── episode-01.mkv
```

The same option is available for queued and batch downloads. A per-item destination takes precedence over a destination supplied for the whole batch.

- Android 10+: files are placed using MediaStore's relative path.
- Android 9 and below: folders are created under the public Downloads directory. The host app must hold `WRITE_EXTERNAL_STORAGE` (see [Quick start](#quick-start)).
- Paths are treated as relative to `Download`. Absolute paths and traversal segments such as `..` are rejected.
- The destination is persisted with the download, so queued and paused items retain it after process restarts.
- If the requested subfolder cannot be used, the library falls back to the Download root and logs a warning.

## Retry and resume behavior

TurboDownloader stores chunk progress and temporary chunk files so a retry can continue from the last saved byte range.

- Retryable network/server failures use an exponential backoff policy with jitter.
- HTTP `408`, `429`, and `5xx` responses are retried; other `4xx` responses fail immediately.
- Resumed requests use HTTP Range requests and validators (`ETag` / `Last-Modified`) when available.
- If the remote file has changed, the transfer fails rather than mixing bytes from different file versions.
- If a server does not support the required range behavior for parallel chunks, the download can fail with `RangeNotSupportedException`; use `setThread(1)` for such servers.
- When the app process is killed during a transfer, an unfinished `RUNNING` item is restored as `PAUSED` and can be resumed.

Configure retries with `Builder.setRetryPolicy(...)`. The default policy in the current release uses up to five attempts, exponential backoff from 2 seconds up to 60 seconds, and ±20% jitter.

## Builder options

| Option | Description |
|---|---|
| `setThread(count)` | Number of chunks used for one file (1–16, default 4) |
| `setAutoThreading(true)` | Picks the chunk count from the file size instead of `setThread` |
| `setShowFormatter(true)` | Enables formatted speed and ETA information |
| `enableSchedule(true)` | Sets the initial value of scheduling; scheduling is optional |
| `setRetryPolicy(policy)` | Configures automatic retry behavior |

## Scheduled downloads

TurboDownloader supports an optional **one-time** download window. Scheduling is disabled by default.

```kotlin
val downloader = TurboDownloader.Builder(context)
    .setThread(8)
    .build()

// Enable scheduling on the live instance.
downloader.scheduleEnabled = true

downloader.setSchedule(
    DownloadSchedule(
        startAtMillis = startTimeMillis,
        endAtMillis = endTimeMillis
    )
)
```

<details>
<summary><b>☕ Java</b></summary>

```java
TurboDownloader downloader = new TurboDownloader.Builder(context)
        .setThread(8)
        .build();

// Enable scheduling on the live instance.
downloader.setScheduleEnabled(true);

downloader.setSchedule(new DownloadSchedule(startTimeMillis, endTimeMillis));
```

</details>

Useful APIs:

```kotlin
downloader.scheduleEnabled = true
downloader.setSchedule(schedule)
val savedSchedule = downloader.currentSchedule()
downloader.clearSchedule()
downloader.reconcileSchedule()
```

<details>
<summary><b>☕ Java</b></summary>

```java
downloader.setScheduleEnabled(true);
downloader.setSchedule(schedule);
DownloadSchedule savedSchedule = downloader.currentSchedule();
downloader.clearSchedule();
downloader.reconcileSchedule();
```

</details>

Important behavior:

- The end time must be after the start time and in the future; a window may already have started.
- When the window is closed, immediate downloads wait and queued items remain queued.
- The window does not repeat automatically.
- The enabled state and schedule are persisted. If scheduling is enabled when the app process starts, call `reconcileSchedule()` to re-arm or recover the saved schedule.
- Disabling scheduling stops enforcing the window but keeps the saved window.
- A download manually paused by the user remains paused.
- A force-stop from Android system settings clears alarms. The user must open the app again; this is an Android platform restriction.

### Android version considerations

- **Android 12+ (API 31+)**: exact-alarm access may be required for the window to fire on time in the background. Without it, Android may deliver an inexact alarm later.
- **Android 13+ (API 33+)**: the host app should request notification permission at runtime. Without it, progress and scheduling-related notifications cannot be displayed.
- **Android 14+ (API 34+)**: the download foreground service uses the `dataSync` service type.
- **Android 15+ (API 35+)**: Android applies a time limit to `dataSync` foreground services. TurboDownloader handles the service timeout by saving progress and pausing transfers; the host can resume them when the app returns.
- Some device manufacturers apply additional background restrictions. Users may need to allow background activity or autostart in system settings.

The library declares the permissions it needs in its manifest, including network, notification, foreground-service, boot-receiver, and scheduling permissions. The host app remains responsible for runtime permission UX and any device-specific settings guidance.

## Notifications

TurboDownloader manages its download notifications. The host app does not need to implement progress notifications itself.

Notifications support actions based on the download state:

| State | Available actions |
|---|---|
| Running | Pause, Cancel |
| Paused | Resume, Cancel |
| Failed | Resume, Cancel |
| Completed | No action |

Running notifications can show downloaded size, total size, transfer speed, and estimated time remaining. Notification strings are Android resources and can be overridden by the host app. English defaults and Persian translations are included.

## Torrent downloads

Since 1.9.0 (release candidate 1.9.0-rc1) the optional `turbodownloader-torrent` module downloads magnet links and `.torrent` files with [libtorrent4j](https://github.com/aldenml/libtorrent4j) 2.1.0-39 (libtorrent 2.x, MIT). It is a separate artifact, so apps that only download over HTTP do not pay for it. It does not depend on the core module and can be used on its own.

### Install

The native libtorrent code is **opt-in**: add the module plus one native artifact per ABI you ship.

```kotlin
dependencies {
    implementation("com.github.RareStarDev.TurboDownloader:turbodownloader-torrent:LatestVersion")

    // libtorrent native code, one artifact per ABI (pick the ones you ship)
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-39") // emulators
    implementation("org.libtorrent4j:libtorrent4j-android-x86:2.1.0-39")
}
```

Groovy (`build.gradle`):

```groovy
dependencies {
    implementation 'com.github.RareStarDev.TurboDownloader:turbodownloader-torrent:LatestVersion'

    // libtorrent native code, one artifact per ABI (pick the ones you ship)
    implementation 'org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39'
    implementation 'org.libtorrent4j:libtorrent4j-android-arm:2.1.0-39'
    implementation 'org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-39' // emulators
    implementation 'org.libtorrent4j:libtorrent4j-android-x86:2.1.0-39'
}
```

Without a native artifact for the device ABI, `TurboTorrent.isNativeLibraryAvailable()` returns false and `Builder.build()` throws `IllegalStateException`.

Size impact (libtorrent4j 2.1.0-39). Android stores the `.so` files uncompressed in the APK, so each ABI adds about the uncompressed size to the APK and to the installed app; Play/App Bundle splits deliver only the device ABI. Both 64-bit libraries are 16 KB page aligned (Android 15+ requirement).

| ABI | Artifact | Download (jar) | Added to APK (`libtorrent4j.so`) | 16 KB pages |
|---|---|---|---|---|
| arm64-v8a | `libtorrent4j-android-arm64` | 5.9 MB | 15.1 MB | ✅ |
| armeabi-v7a | `libtorrent4j-android-arm` | 5.2 MB | 13.1 MB | n/a (32-bit) |
| x86_64 | `libtorrent4j-android-x86_64` | 5.7 MB | 15.6 MB | ✅ |
| x86 | `libtorrent4j-android-x86` | 5.8 MB | 15.6 MB | n/a (32-bit) |

The Java part (`libtorrent4j`, 0.8 MB, pulled in by the module) is removed by R8 when the app never uses `TurboTorrent`.

### Usage

```kotlin
val torrent = TurboTorrent.Builder(context)
    .setDownloadRateLimit(0)          // bytes/s, 0 = unlimited
    .setShowNotifications(true)       // foreground service + per-torrent notification
    .build()                          // one engine per process

val id = torrent.addMagnet("magnet:?xt=urn:btih:...", destinationSubfolder = "Torrents")
// or: torrent.addTorrentFile(file), torrent.addTorrentUri(uri), torrent.addTorrentBytes(bytes)
// or: lifecycleScope.launch { torrent.addTorrentUrl("https://example.com/file.torrent") }

lifecycleScope.launch {
    torrent.torrentState().collect { states ->
        val state = states[id] ?: return@collect
        // state.status, percent, downloadedBytes, totalBytes, downloadSpeedBytesPerSec,
        // peers, seeds, remainingTimeMillis, files, savedFiles, error
    }
}

torrent.selectFiles(id, intArrayOf(0, 2))   // download only these files
torrent.pause(id); torrent.resume(id)
torrent.cancel(id)                          // stop and delete partial data
torrent.remove(id, deleteFiles = false)     // forget a finished torrent (optionally delete its files)
```

<details>
<summary><b>☕ Java</b></summary>

```java
TurboTorrent torrent = new TurboTorrent.Builder(context)
        .setDownloadRateLimit(0)          // bytes/s, 0 = unlimited
        .setShowNotifications(true)       // foreground service + per-torrent notification
        .build();                         // one engine per process

String id = torrent.addMagnet("magnet:?xt=urn:btih:...", "Torrents");
// or: torrent.addTorrentFile(file), torrent.addTorrentUri(uri), torrent.addTorrentBytes(bytes)
// or: torrent.addTorrentUrlAsync("https://example.com/file.torrent")
//             .thenAccept(newId -> Log.d("App", "added " + newId));

torrent.addStateListener(states -> {       // main thread by default
    TorrentState state = states.get(id);
    if (state == null) return;
    // state.getStatus(), getPercent(), getDownloadedBytes(), getTotalBytes(),
    // getDownloadSpeedBytesPerSec(), getPeers(), getSeeds(), getRemainingTimeMillis(),
    // getFiles(), getSavedFiles(), getError()
});

torrent.selectFiles(id, new int[]{0, 2});  // download only these files
torrent.pause(id); torrent.resume(id);
torrent.cancel(id);                        // stop and delete partial data
torrent.remove(id, false);                 // forget a finished torrent (optionally delete its files)
```

</details>

### Behavior

- **Ids** are the lowercase hex info-hash (v1, or the truncated v2 hash for v2-only magnets). Adding the same torrent again returns the same id.
- **Statuses:** `METADATA` (magnet waiting for the torrent info), `CHECKING`, `DOWNLOADING`, `PAUSED`, `SAVING` (copying to Download), `COMPLETED`, `FAILED`.
- **Destination:** while downloading, data lives in the app's private no-backup storage. When the torrent finishes, every selected file is copied to the public `Download` folder (`Download/<subfolder>/<torrent folders>/<file>`) through MediaStore on Android 10+ or directly on Android 9 and lower (the app must hold `WRITE_EXTERNAL_STORAGE` there). The private copy is then deleted. `TorrentState.savedFiles` holds the resulting Uris.
- **Persistence:** every torrent is stored with its libtorrent resume data. After process death or a reboot the next `build()` restores it with the bytes already downloaded and the user's pause state; a user-paused torrent stays paused.
- **Foreground service:** while a torrent is active a `dataSync` foreground service keeps the process alive and shows one notification per torrent with Pause / Resume / Cancel. Turn it off with `setShowNotifications(false)`.
- Finished torrents are not seeded.
- `TorrentManager` and `enableTorrent` in the core module stay deprecated no-ops for binary compatibility; use `TurboTorrent` instead.

## Java usage

Every usage example above shows Kotlin by default; open **☕ Java** under it for the Java version.
Since 1.9.0 (release candidate 1.9.0-rc1) the whole API can be used from Java:

- **Setup:** add the JitPack repository and the core dependency as in [Installation](#installation), with Java 8 or later for lambdas. No core library desugaring is needed: `CompletableFuture` is available from API 24, the minimum SDK. (The sample app enables desugaring only because its schedule screen uses `java.time` on API 24-25.)
- **CompletableFuture instead of suspend functions:** `startDownloadAsync`, `addToQueuesAsync`, `startDownloadsAsync`, `startDownloadsFromUrlsAsync`, `addAllToQueuesAsync`, `addAllToQueuesFromUrlsAsync` and `cancelAsync(String)` return a `CompletableFuture`; use `thenAccept` and `exceptionally`.
- **String ids:** `pause(String)`, `resume(String)` and `removeDownloadFile(String, boolean)` take the id string returned by the `Async` methods.
- **Listeners instead of flows:** `addDownloadStateListener(listener[, executor])`, `removeDownloadStateListener`, `getDownloadStates()`; `setNotificationClickListener(id -> ...)`. Read `state.getIdValue()`, `state.getStatus()`, `result.getIdValues()` and `accepted.getIdValue()`. Listeners run on the main thread unless you pass an `Executor`; `release()` stops them.
- **Java constructors:** `new BatchDownloadItem(url)` and `new BatchDownloadItem(url, fileName, subfolder)` work from Java; the two-argument `(url, fileName)` constructor is not visible from Java. Default arguments have overloads such as `new RetryPolicy()`, `new RetryPolicy(3)`, `enableSchedule()` and `schedule.isActive()`; `RetryPolicy.getNONE()` is static. Kotlin `object` helpers are called through `INSTANCE`, for example `StoragePermissionChecker.INSTANCE.hasStoragePermission(context)`.

A complete, compiled example is in [`JavaUsageSample.java`](app/src/main/java/com/rarestardev/sample/java/JavaUsageSample.java).

## Sample app

The repository includes a sample application in the `:app` module. It demonstrates:

- Adding a URL and choosing start-now or queue behavior
- Active, queued, completed, and failed download lists
- Progress, speed, and ETA presentation
- Pause, resume, and cancel actions
- Concurrent-download settings
- Scheduled downloads and related permission guidance
- A torrent screen (magnet link, `.torrent` URL or file; progress, peers, pause, resume, cancel)
- `JavaUsageSample.java`: the core and torrent APIs used from Java (compiled with the app)

## Build and test

Clone the repository and use the included Gradle wrapper.

```bash
./gradlew :turbodownloader:testDebugUnitTest
./gradlew :turbodownloader-torrent:testDebugUnitTest
./gradlew :app:testDebugUnitTest
./gradlew :turbodownloader:lintDebug :app:lintDebug
./gradlew :turbodownloader:assembleRelease :turbodownloader-torrent:assembleRelease
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

Instrumented tests (`./gradlew :turbodownloader:connectedDebugAndroidTest`) need a device or emulator. `PublicApiDownloadTest` and `JavaPublicApiDownloadTest` download real files from dl.google.com and are skipped when that host is not reachable. The torrent tests (`./gradlew :turbodownloader-torrent:connectedDebugAndroidTest`) need no internet: they seed generated files from a second libtorrent session on `127.0.0.1`. `TorrentInternetSmokeTest` downloads part of the Debian netinst torrent from public peers and runs only with the instrumentation argument `-e torrentInternet true`.

### API documentation

The KDoc API reference is generated with [Dokka](https://github.com/Kotlin/dokka):

```bash
./gradlew :turbodownloader:dokkaGenerate
```

Open `TurboDownloader/build/dokka/html/index.html` in a browser. The optional **API docs** workflow (run by hand from the Actions tab) can publish the same pages to GitHub Pages once Pages is enabled for the repository.

The GitHub Actions workflow runs the unit tests and lint and assembles the library and sample app for pushes and pull requests targeting `master`.

For development setup and pull-request guidelines, see [CONTRIBUTING.md](CONTRIBUTING.md).

Pushing a version tag (for example `1.8.1`) runs the Release workflow, which checks that the tag matches the version in `TurboDownloader/build.gradle.kts`, runs the library unit tests, and attaches the release AAR to the GitHub Release. JitPack builds the published artifact from the same tag. Maven Central publishing is prepared but not active yet; see [docs/PUBLISHING.md](docs/PUBLISHING.md).

## Changelog

Release notes for every version are in [CHANGELOG.md](CHANGELOG.md) and on the [GitHub Releases](https://github.com/Rarestardev/TurboDownloader/releases) page.

## Roadmap

- [x] Download queue
- [x] Retry failed downloads
- [x] Download scheduler
- [x] Download listener / state updates
- [ ] Download priority
- [ ] Download groups
- [ ] Wi-Fi-only downloads
- [ ] Download speed limiter
- [ ] More customizable notifications
- [ ] Jetpack Compose components

## Contributing and support

- Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.
- Report bugs and request features with the [issue templates](https://github.com/Rarestardev/TurboDownloader/issues/new/choose).
- Report security problems privately, as described in [SECURITY.md](SECURITY.md).
- Everyone taking part in the project is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Used by

TurboDownloader was developed for and is used in production by **Ertebat Gostaran Ronak** (<span dir="rtl">ارتباط گستران روناک</span>).

- [RonakFilm](https://cafebazaar.ir/app/com.ronak.ronakfilm), the RonakFilm Android app on Cafe Bazaar

## License

TurboDownloader is licensed under the [Apache License 2.0](LICENSE).

Copyright 2026 Soheyl Darzi and Ertebat Gostaran Ronak. See [NOTICE](NOTICE).

## Author

**Soheyl Darzi**  
[GitHub: @Rarestardev](https://github.com/Rarestardev)

Issues, ideas, and contributions are welcome. If TurboDownloader is useful in your project, consider giving the repository a ⭐.
