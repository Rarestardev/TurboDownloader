# 🚀 TurboDownloader

A fast, lightweight and powerful multi-thread download manager for Android written in Kotlin.

TurboDownloader supports resumable downloads, foreground service, download notifications, Room persistence, and an easy-to-use Builder API.

---

[![](https://jitpack.io/v/Rarestardev/TurboDownloader.svg)](https://jitpack.io/#Rarestardev/TurboDownloader)
[![Android CI](https://github.com/Rarestardev/TurboDownloader/actions/workflows/android-ci.yml/badge.svg?branch=master)](https://github.com/Rarestardev/TurboDownloader/actions/workflows/android-ci.yml)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](https://www.apache.org/licenses/LICENSE-2.0)

## ✨ Features

- 🚀 Multi-thread downloading
- 📚 Batch downloads: start or queue many links at once (for example a whole season)
- ⏸ Pause & Resume downloads
- ❌ Cancel downloads
- 📂 Automatic file merging
- 🔔 Foreground Service notifications
- 📊 Real-time progress updates
- 💾 Download persistence using Room
- 📱 Android 7.0+ (API 24)
- ⚡ Kotlin First
- 🧩 Easy Builder API
- 🕒 One-time download windows, turned on or off at runtime
- 🔁 Failed downloads resume from where they stopped (`Range` + `If-Range`), never from zero
- ⏳ Automatic retries with exponential backoff and jitter
- 🛟 Downloads interrupted by a killed process come back as paused, ready to resume
- 🎯 Lightweight & easy to integrate

---

## Screenshots

The sample app (`:app`) is a dark Material 3 download manager. The images below were captured on a running Android emulator (`sdk_gphone16k_x86_64`, 1080×2424) with real transfers, not assembled in an image editor.

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/01-empty.png" width="220" alt="Empty download list in the dark theme"><br/><sub>Empty list</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/02-add-download.png" width="220" alt="Add download sheet with URL, file name, and start or queue actions"><br/><sub>Add a download</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/03-active.png" width="220" alt="Active downloads with progress, speed, and pause or cancel actions"><br/><sub>Active downloads</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/04-completed.png" width="220" alt="Completed download with open and delete actions"><br/><sub>Completed</sub></td>
    <td align="center"><img src="docs/screenshots/05-schedule.png" width="220" alt="Download schedule screen with exact-alarm permission"><br/><sub>Schedule</sub></td>
    <td align="center"><img src="docs/screenshots/06-schedule-permissions.png" width="220" alt="Schedule window, battery optimization helpers, and presets"><br/><sub>Schedule permissions</sub></td>
  </tr>
</table>

## Installation

### Step 1

Add JitPack repository:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

### Step 2

Add dependency:

```kotlin
dependencies {
    implementation("com.github.RareStarDev:TurboDownloader:1.8.0")
}
```

With a version catalog (`gradle/libs.versions.toml`), only the version entry changes when you upgrade:

```toml
[versions]
turbodownloader = "1.8.0"

[libraries]
turbodownloader = { module = "com.github.RareStarDev:TurboDownloader", version.ref = "turbodownloader" }
```

---

## Quick Start

```kotlin
val downloader = TurboDownloader.Builder(
    activity = this,
    context = this
)
    .setThread(8)
    .setDir(getExternalFilesDir(null)!!)
    .setShowFormatter(true)
    .setPermissionChecked(true)
    .build()
```

Start download:

```kotlin
val id = downloader.startDownload(
    url = "https://example.com/video.mp4",
    fileName = "video.mp4"
)
```

Pause:

```kotlin
downloader.pause(id)
```

Resume:

```kotlin
downloader.resume(id)
```

Cancel:

```kotlin
downloader.cancel(id)
```

Release completed downloads:

```kotlin
downloader.release()
```

---

## Observe Download State

```kotlin
lifecycleScope.launch {
    downloader.downloadState().collect { states ->
        // Observe download states
    }
}
```

---

## Batch downloads (several links at once)

Since 1.7.0 you can hand the library a whole list of links, for example every episode of a
season, with one call. Each link becomes its own download: its own `DownloadId`, progress,
notification, pause, resume and retries, exactly as if you had called `startDownload` for it.

```kotlin
// Let 2 episodes download at the same time; the rest wait their turn (1..5, default 1).
downloader.maxConcurrentDownloads = 2

val season = (1..10).map { ep ->
    val code = "S01E%02d".format(ep)
    BatchDownloadItem(
        url = "https://cdn.example.com/my-show/season-1/$code.mkv",
        fileName = "My Show $code.mkv" // optional
    )
}

lifecycleScope.launch {
    val result = downloader.startDownloads(season)

    // One entry per input link, in the same order.
    result.items.forEach { item ->
        when (item) {
            is BatchItemResult.Accepted -> Log.i("App", "Episode ${item.index + 1}: ${item.id}")
            is BatchItemResult.Rejected -> Log.w("App", "Skipped ${item.url}: ${item.reason}")
        }
    }

    val ids = result.ids // pause/resume/cancel each one, or observe downloadState()
}
```

Plain URLs work too; each file is then named from the last part of its link
(`.../S01E03.mkv` becomes `S01E03.mkv`):

```kotlin
val result = downloader.startDownloads(
    listOf(
        "https://cdn.example.com/my-show/season-1/S01E01.mkv",
        "https://cdn.example.com/my-show/season-1/S01E02.mkv",
        "https://cdn.example.com/my-show/season-1/S01E03.mkv"
    )
)
```

To save the whole season without starting it, use `addAllToQueues(...)` (same arguments).
The items stay held like `addToQueues` items until you call `resume(id)` or an enabled
schedule reaches its start time.

How a batch behaves:

| Topic | Behavior |
|-------|----------|
| Network | `startDownloads` waits for a network **once** for the whole batch (same wait and `NetworkConnectionListener` calls as `startDownload`). If none appears, nothing is saved and every valid link is rejected with `NO_NETWORK`. `addAllToQueues` does not wait. |
| Order and concurrency | Links are saved and admitted in list order. At most `maxConcurrentDownloads` files transfer at once; the others are shown as paused (waiting for a slot) and start in list order as slots free up. `setThread(...)` still controls the chunks inside each file. |
| Schedule | While a schedule window is closed the links are held as `QUEUED` and start when it opens, like a single `startDownload`. |
| Invalid links | Blank (`BLANK_URL`), malformed or non-`http(s)` (`INVALID_URL`) and repeated (`DUPLICATE_URL`, the first copy is kept) links are skipped; the valid ones still start. |
| Failures | A valid link that fails later (404, unreachable host) fails on its own like any download and frees its slot; it never stops the rest of the batch. |
| File names | `fileName` when given, else the link's last path segment, else `file_<time>_<position>.<ext>`. Names that repeat inside a batch (in the same folder) get `_2`, `_3`, … so two links never write to the same file. |
| Empty list | Returns an empty result immediately. |

---

## Save into a subfolder of Download

Since 1.8.0 a download can be saved in a folder inside the public `Download` folder instead
of its root. Pass `destinationSubfolder`; leave it out (or pass `null`) to keep the file in
the `Download` root exactly as before.

```kotlin
// -> Download/روناک فیلم/Silo/Silo.S01E01.mkv
val id = downloader.startDownload(
    url = "https://cdn.example.com/silo/Silo.S01E01.mkv",
    fileName = "Silo.S01E01.mkv",
    destinationSubfolder = "روناک فیلم/Silo"
)

// Held in the queue; it still lands in the folder when it is started later.
downloader.addToQueues(
    url = "https://cdn.example.com/silo/Silo.S01E02.mkv",
    destinationSubfolder = "روناک فیلم/Silo"
)

// Batch: one folder per item...
downloader.startDownloads(
    listOf(
        BatchDownloadItem("https://cdn.example.com/silo/s1/E01.mkv", destinationSubfolder = "روناک فیلم/Silo/S1"),
        BatchDownloadItem("https://cdn.example.com/silo/s2/E01.mkv", destinationSubfolder = "روناک فیلم/Silo/S2")
    )
)

// ...or one folder for the whole batch (an item's own folder wins).
downloader.addAllToQueues(seasonUrls, destinationSubfolder = "روناک فیلم/Silo")
```

| Topic | Behavior |
|-------|----------|
| Where | Android 10+: MediaStore `RELATIVE_PATH = Download/<subfolder>`; MediaStore creates the folders. Android 9 and lower: the folders are created under the public Downloads directory with the existing `WRITE_EXTERNAL_STORAGE` permission. No new permission is needed. |
| Path rules | Always relative to `Download`. `\` is treated as `/`, each segment is trimmed, empty and `.` segments are dropped, and `: * ? " < > \|` and control characters become `_`. Persian and other Unicode names (for example `روناک فیلم`) are kept. An absolute path (`/sdcard/...`, `C:\...`), a URL or a `..` segment is rejected: the file is saved in the `Download` root and a warning is logged with the `TURBO_DOWNLOADER_LOG` tag. |
| Persistence | The folder is stored with the download (database v5). Queued, paused and failed downloads keep it across process death and reboots. Rows saved by 1.7.x migrate with no folder (the `Download` root). |
| Name conflicts | Same as in the root: on Android 10+ MediaStore picks a free name (`name (1).ext`), below Android 10 the file is overwritten. Inside one batch, repeated names are numbered per folder (`_2`, `_3`, …). |
| Folder cannot be created | The download is not lost: it is saved in the `Download` root and a warning is logged. |
| Result | `DownloadState.Completed.fileUri` points to the file in its folder, so `removeDownloadFile(id, withFile = true)` deletes that file. |

---

## Builder Options

| Method | Description |
|---------|-------------|
| setThread(count) | Chunk threads used inside one file. This is not how many files download at once. |
| setDir(file) | Download destination |
| setPermissionChecked(true) | Automatically request notification permission |
| setShowFormatter(true) | Enable speed & ETA formatter |
| enableSchedule(true) | Optional. Sets the initial value of `scheduleEnabled` only. Omit it to keep the last saved choice and change scheduling later on the instance. |
| setRetryPolicy(policy) | Optional (1.6.0+). Automatic retries with exponential backoff. See [Retries and resuming](#retries-and-resuming). |

---

## Download schedule

Scheduling stays off until you turn it on. Do that on the live instance, not only in the builder:

```kotlin
val downloader = TurboDownloader.Builder(context)
    .setThread(8)
    .build()

if (downloader.scheduleEnabled) {
    downloader.reconcileSchedule()
}

downloader.scheduleEnabled = true
```

`scheduleEnabled` is saved. The next time the process starts, read it and call `reconcileSchedule()` when it is already true so the saved window is armed again after a restart or force-stop.

Turning scheduling on applies the saved window:

- downloads run only between the saved start and end
- the window does not repeat
- outside the window, an immediate download waits; a queued item stays queued
- when the start time is reached, the library waits for a network the same way `startDownload` does, then queued items start; a download you paused yourself stays paused
- if the process comes back while the window is still open (reboot, an app update, or a missed start), work starts immediately, or a moment later from boot so a `dataSync` foreground service is not started directly from `BOOT_COMPLETED`
- if the window has already ended when the process comes back (device off past the end time, missed end alarm), the saved window is cleared, scheduling stays enabled, and those transfers are **not** started. New downloads are no longer blocked by the expired window
- after a normal end (the end alarm fires while the app can run), they stay paused until `clearSchedule()`
- a download you paused yourself stays paused
- a download that was running when the process was killed mid-window is paused with a schedule reason and resumes when that window is applied again

Turning scheduling off keeps the saved window but stops enforcing it. Downloads that the window itself had paused may continue. Items added only to the queue stay held, and a download you paused yourself stays paused. Set `scheduleEnabled = true` again to arm the same window. Opening the app or calling `reconcileSchedule()` does not start those held items.

```kotlin
downloader.maxConcurrentDownloads = 2
```

`maxConcurrentDownloads` defaults to 1, is saved, and accepts only 1 through 5. It is not a builder option. It limits how many files transfer at the same time. `setThread` still sets how many chunks one file uses. Lowering the value keeps the earliest active files and cooperatively pauses the later ones, with their progress intact, until a slot is free. That pause is not a manual pause, a failure, or a cancellation. Raising the value resumes those held files. It does not start items that were only added to the queue. A scheduled queue does not count as finished while one of its files is still held for this limit.

`startDownload` is the immediate download. It starts at once when scheduling is off or the window is already open, and waits only when a saved window is still closed.

`addToQueues` never starts a download by itself. Not when scheduling is off, not when the window is already open, and not when a second item is added. Call `resume(id)` to start that held item explicitly. An enabled schedule also starts held items when its start time arrives.

After that scheduled run, the host can ask the library to stop its own download service and report that the queue finished:

```kotlin
downloader.finishAfterScheduledQueue = true
downloader.setScheduledQueueFinishedListener {
    finishAndRemoveTask()
}
```

`finishAfterScheduledQueue` defaults to false, is saved, and is not a builder option. The library stops only its download foreground service, which removes that notification. `finishAndRemoveTask()` finishes the app's activities and removes its task from Recents. It does not kill the process and it is not a force-stop. Android may keep the process cached.

The callback runs once per schedule start, and only when every download released by that start has completed and nothing is still transferring. It does not run for an empty queue, for one finished item while another from that run is still queued, running, paused, retrying, failed, or cancelled, or merely because the window ended. A download you paused before the run, or added to the queue after the run started, is not part of that run. A new queue entry stays held. An unrelated download that is still running keeps the service and the screen up. A failed item in the run stays unresolved until it later completes successfully.

Change the window only while scheduling is on:

```kotlin
downloader.scheduleEnabled = true
downloader.setSchedule(
    DownloadSchedule(
        startAtMillis = start,
        endAtMillis = end
    )
)
downloader.clearSchedule()
val saved = downloader.currentSchedule()
```

`setSchedule`, `clearSchedule`, and `reconcileSchedule` throw if scheduling is off. `currentSchedule()` still returns a window that was kept while scheduling is off. The end must be after the start and in the future. A window may already have started.

Exact alarms, permissions, and host-app requirements by Android version:

- Android 7 through 11 (API 24–30): the window fires at the chosen time without an extra alarm permission. `PendingIntent` flags are `FLAG_IMMUTABLE`.
- Android 12 (API 31) and later: the window opens on time in the background only if exact alarms are allowed. `exactAlarmAccess()` reports whether that permission is required, whether it is granted, and a `settingsIntent` (`Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM`) the host can start. Without the permission the library falls back to inexact `setAndAllowWhileIdle` alarms (they may be late by many minutes). If an alarm fires but Android refuses to start the foreground service (`ForegroundServiceStartNotAllowedException`), the library posts a notification the user can tap to start the run, and remembers the pending start so `reconcileSchedule()` (call it when the app returns to the foreground) can retry. The library listens for `AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` and re-arms alarms when the user grants the permission.
- Android 13 (API 33) and later: exact alarms are denied by default for apps that target API 33+. Also request `POST_NOTIFICATIONS` at runtime. The library already declares the permission, but it cannot show the progress notification, the blocked-start notification, or the timeout notice without it.
- Android 14 (API 34) and later: the download service is a `dataSync` foreground service. The library manifest already declares `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_DATA_SYNC`.
- Android 15 (API 35) and later: a `dataSync` foreground service may run for about six hours out of a 24-hour window when the host targets API 35+. The library implements `Service.onTimeout`. When the quota is exhausted it pauses and saves transfers, shows a notification, and stops the service instead of crashing. Opening the app and calling `reconcileSchedule()` (or tapping Resume) continues from the saved bytes. The six-hour quota typically resets when the app is in the foreground. The library never starts that service directly from `BOOT_COMPLETED` or `MY_PACKAGE_REPLACED`.
- Reboot, app update, time, and time zone: the library manifest declares `RECEIVE_BOOT_COMPLETED` and a receiver for `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, and `TIMEZONE_CHANGED` (`exported="false"`). Alarms are re-armed automatically; still call `reconcileSchedule()` when the process starts if `scheduleEnabled` is already true.

OEM battery savers (Xiaomi / MIUI, some other vendors) can still drop alarms even when exact alarms are allowed. The library cannot enable Autostart or ignore-battery-optimizations by itself, and it does not declare `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (restricted on Google Play). Use `downloader.isIgnoringBatteryOptimizations()`, `downloader.appDetailsSettingsIntent()`, and `downloader.batteryOptimizationListIntent()` (or `OemBackgroundRestrictions`) to send the user to system settings. On MIUI also ask them to enable Autostart; that screen has no stable public intent.

A **force-stop** from system settings clears alarms and blocks `BOOT_COMPLETED` until the user opens the app again. That is an Android limitation; the library cannot work around it.

The library manifest already declares `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `INTERNET`, and `ACCESS_NETWORK_STATE`.

---

## Retries and resuming

Since 1.6.0 a download never starts again from zero because of an error.

**Where progress is kept.** Each download has one private temp folder, `filesDir/{downloadId}_tmp`, with one `chunk_{index}.part` file per chunk, plus one row per chunk in Room. On every start the real `.part` length is used, and the next request asks only for the missing bytes with `Range: bytes={start + downloaded}-{end}`.

**When partial data is deleted.** Only in two cases:

- after `cancel(id)` (the row, the chunk rows and the temp folder are removed), or
- after the chunks were merged successfully into the final file.

A retry, a pause, a schedule end, a killed process and the `Failed` state all keep the `.part` files and chunk rows.

**Automatic retries.** A failing transfer is retried with exponential backoff, cap and jitter. Every retry resumes from the saved bytes:

```kotlin
val downloader = TurboDownloader.Builder(context)
    .setRetryPolicy(
        RetryPolicy(
            maxAttempts = 5,            // including the first attempt
            initialDelayMillis = 2_000, // wait before the 1st retry
            maxDelayMillis = 60_000,    // cap for one wait
            multiplier = 2.0,           // 2s, 4s, 8s, 16s ...
            jitterRatio = 0.2           // ±20% randomness
        )
    )
    .build()
```

The values above are the defaults, so `setRetryPolicy` is optional. `RetryPolicy.NONE` disables automatic retries. A pause or schedule end during a backoff wait is applied at once. The download manager is shared by the whole process, so the last built `TurboDownloader` defines the policy.

**After the last attempt** the download becomes `Failed` and keeps its data. `resume(id)`, or the **Resume** button of the failed notification, continues from the saved bytes.

**Server checks (`206`, `ETag`, `If-Range`).**

- The `ETag` and `Last-Modified` of the file are saved when the download is created (HEAD request), or from the first successful response when the HEAD had none. Resumed requests send `If-Range` with the strong ETag, or with `Last-Modified` when the ETag is weak or missing.
- `206 Partial Content` starting at the requested byte: the bytes are appended to the chunk.
- `200 OK` for the first chunk (starts at byte 0): the server ignored the range, so only that chunk's `.part` file is truncated and downloaded again from its start. Progress is corrected accordingly.
- `200 OK` for any other chunk: the download fails with `RangeNotSupportedException`. The full body starts at byte 0 and cannot be mapped to that chunk, so nothing wrong is written. Use `setThread(1)` for such servers.
- `200 OK` with a different `ETag`/`Last-Modified`, or `416`: the file changed on the server. The download fails with `RemoteFileChangedException`, because old and new bytes must not be mixed. Cancel it and start it again.
- `408`, `429` and `5xx` are retried. Other `4xx` codes fail at once.
- A chunk is marked complete only when exactly its length is on disk. A connection that closes early is resumed by the next retry.

`RangeNotSupportedException` and `RemoteFileChangedException` extend `NonRetryableDownloadException` (an `IOException`) and are available in `DownloadState.Failed.error`.

**Process killed.** When the app process dies during a download (swiped away, out of memory, crash, or an Android 15+ `dataSync` timeout), the Room row would stay `RUNNING`. When the download manager starts again it marks such rows `PAUSED` and publishes `DownloadState.Paused`. If scheduling is enabled and a window is still open, the pause reason is `SCHEDULE`, so the next schedule-start (boot alarm, a short-delayed start, or `reconcileSchedule()`) resumes them. Otherwise the reason is a manual pause: your UI, and the paused notification while the service runs, shows **Resume**, and they do not restart on their own. Resume always continues from the saved bytes. No Room schema change is required for this distinction.

---

## Notifications

The library posts its own notifications. The host app needs no notification code.

User-visible notification text never includes the library name. While the download service is starting, the foreground notification title is the **host app's launcher label** (`applicationInfo.loadLabel`) and the text is a neutral "Downloading…" (`turbo_notification_service_title` may override the title when it is non-empty). The notification channel id stays `turbodownloader_channel` so existing installations keep their importance and user settings; the user-visible channel name defaults to "Downloads" (`turbo_notification_channel_name`). Calling `NotificationManager.createNotificationChannel` again updates that visible name and description.

| State | Actions |
|-------|---------|
| Running | Pause, Cancel |
| Paused | Resume, Cancel |
| Failed | Resume, Cancel |
| Completed | none |

**Progress text (1.6.0+).** The running notification shows the downloaded size, the total file size and the speed. The paused notification shows the size without the speed:

| State | Title | Text | Sub text |
|-------|-------|------|----------|
| Running | `در حال دانلود 45%` | `120.5 MB / 1.20 GB • 2.3 MB/s` | `3m 10s مانده` (time left, when it can be estimated) |
| Running, total size unknown | `در حال دانلود` | `120.5 MB • 2.3 MB/s` | none. The progress bar is indeterminate |
| Paused | `دانلود متوقف شد` | `45% • 120.5 MB / 1.20 GB` | none |
| Paused, total size unknown | `دانلود متوقف شد` | `120.5 MB` | none |

- Sizes use binary units (1 KB = 1024 B) and Latin digits on every device language (`FormatUtils.formatBytes`).
- The speed is smoothed with an exponential moving average over about 1-second windows (`SpeedCalculator`), so it does not jump on every packet. The same smoothed value is in `DownloadProgress.speedBytesPerSec`, and the time left is in `remainingTimeMillis`.
- The notification is updated at most about once per second per download (`NotificationThrottle`), so Android does not drop updates.

- **Resume** continues from the saved bytes, from both `Paused` and `Failed`.
- **Cancel** stops the transfer and deletes its row, chunk rows and temp folder, then removes the notification.

The button labels are string resources. Override any of them in your app's `res/values*/strings.xml`:

```xml
<string name="turbo_notification_action_pause">Pause</string>
<string name="turbo_notification_action_resume">Resume</string>
<string name="turbo_notification_action_cancel">Cancel</string>
<string name="turbo_notification_failed_text">Tap Resume to continue where it stopped</string>
<string name="turbo_notification_running_title">Downloading %1$d%%</string>
<string name="turbo_notification_running_title_unknown_total">Downloading</string>
<string name="turbo_notification_running_text">%1$s / %2$s • %3$s</string>
<string name="turbo_notification_running_text_unknown_total">%1$s • %2$s</string>
<string name="turbo_notification_eta">%1$s left</string>
<string name="turbo_notification_paused_text">%1$d%% • %2$s / %3$s</string>
<string name="turbo_notification_paused_text_unknown_total">%1$s</string>
<string name="turbo_notification_paused_title">Download paused</string>
<string name="turbo_notification_completed_title">Download complete</string>
<string name="turbo_notification_completed_text">The file is ready</string>
<string name="turbo_notification_failed_title">Download failed</string>
<string name="turbo_notification_service_title"></string>
<string name="turbo_notification_service_text">Downloading…</string>
<string name="turbo_notification_channel_name">Downloads</string>
<string name="turbo_notification_channel_description">Download status and progress</string>
<string name="turbo_notification_schedule_blocked_title">Scheduled download did not start</string>
<string name="turbo_notification_schedule_blocked_text">Tap to start the download. On Android 12 and later, also allow exact alarms.</string>
<string name="turbo_notification_timeout_title">Download stopped by a system limit</string>
<string name="turbo_notification_timeout_text">Progress is saved. Open the app to continue.</string>
```

Keep the same placeholders: `%1$d` is the percent, and the `%s` values are already formatted sizes and speed.

Leave `turbo_notification_service_title` empty (the default) to keep the host app's label as the service notification title.

Library defaults are English (`values/strings.xml`). Persian translations ship in `values-fa`. The foreground-service notification body is `turbo_notification_service_text` ("Downloading…"), because that notification stays visible for as long as the service runs.

---

## Download States

- Queued
- Running
- Paused
- Completed
- Failed
- Cancelled

---

## Changelog

### Unreleased

### 1.8.0

- Optional `destinationSubfolder` to save a download in a folder inside the public `Download`
  folder (for example `روناک فیلم/Silo`): new parameter of `startDownload`, `addToQueues` and
  `BatchDownloadItem`, plus `startDownloads(items / urls, destinationSubfolder)` and
  `addAllToQueues(items / urls, destinationSubfolder)` for one folder per batch. Without it the
  file is saved in the `Download` root as before. See
  [Save into a subfolder of Download](#save-into-a-subfolder-of-download).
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

### 1.7.0

- New batch API: `startDownloads(items)` and `addAllToQueues(items)` (also with plain URL lists).
  One network wait per batch, list order kept, per-link result (`BatchDownloadResult`), blank,
  malformed and duplicate links skipped, unique file names. See
  [Batch downloads](#batch-downloads-several-links-at-once).
- The sample app accepts several links, one per line.

### 1.6.4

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

### 1.6.3

- The `1.6.3` tag was first created on `fc92062`, which does not include the notification-text fix. It was later moved onto `29e2e2f`. JitPack may still serve a cached build of the first `1.6.3`. Depend on `1.6.4` for the notification, scheduling, and sample-app changes.

### 1.6.2

**Fixed**

- Opening `chunk_downloads.db` no longer crashes hosts that still have database version 1 (TurboDownloader 1.2.1–1.2.3) or 2 (1.4.0). 1.6.1 only registered `MIGRATION_2_3` and `MIGRATION_3_4`, so Room failed with "A migration from 1 to 4 was required but not found." `MIGRATION_1_2` is now included: it rebuilds `downloads` so `status` is TEXT (`DownloadStatus` name), mapping any leftover integer ordinals (`0`..`6`). `MIGRATION_2_3` and `MIGRATION_3_4` are unchanged. Existing in-flight downloads are kept.
- Both internal database builders go through `DownloadDatabase.open()`, which also sets `fallbackToDestructiveMigration(true)` and `fallbackToDestructiveMigrationOnDowngrade(true)` as a last resort. This database only holds resumable chunk state; dropping it loses in-flight resume data, not finished files.
- JitPack no longer publishes two modules that differ only by case. `artifactId` is now `turbodownloader`, matching `include(":turbodownloader")`. Depend on `com.github.RareStarDev:TurboDownloader:1.6.2`.

**Migration notes**

- Hosts upgrading from 1.2.1 can keep unfinished downloads: Room applies 1 → 2 → 3 → 4. Hosts only change the dependency version, for example `turbodownloader = "1.6.2"` in `gradle/libs.versions.toml`.
- No API was removed.

### 1.6.0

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

- `206` check on resumed requests, `ETag`/`Last-Modified` storage and an `If-Range` header. See [Retries and resuming](#retries-and-resuming).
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

---

## Requirements

- Android API 24+
- Kotlin
- Jetpack

## Build and tests

The project uses JDK 17 and the Gradle wrapper included in this repository. Run these commands from the repository root:

```bash
./gradlew :turbodownloader:testDebugUnitTest
./gradlew :app:testDebugUnitTest
./gradlew :turbodownloader:assembleRelease
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`. The GitHub Actions workflow runs the unit tests and assembles the library and sample app for pushes and pull requests targeting `master`.

See [CONTRIBUTING.md](CONTRIBUTING.md) for development setup and pull request guidelines.

---

## Roadmap

- [x] Download Queue
- [ ] Download Priority
- [ ] Download Groups
- [x] Retry Failed Downloads
- [x] Download Scheduler
- [ ] Wi-Fi Only Downloads
- [ ] Download Speed Limiter
- [x] Download Listener
- [ ] Custom Notifications
- [ ] Compose Components

---

## License

Copyright 2026 Rarestardev

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

A copy of the license is included in [LICENSE](LICENSE).

---

## Author

Developed by **Soheyl Darzi**

GitHub:
https://github.com/RareStarDev

---

## Contributing

Contributions, issues and feature requests are welcome!

If you like this project, please ⭐ the repository.
