# Module TurboDownloader

A resumable, multi-threaded download manager for Android.

Create one [com.rarestardev.turbodownloader.core.TurboDownloader] with its `Builder`, start downloads
with `startDownload` or `startDownloads`, and collect `downloadState()` to observe progress. Files are
saved in the public `Download` folder, optionally inside a `destinationSubfolder`.

Source code, installation and guides: https://github.com/Rarestardev/TurboDownloader

# Package com.rarestardev.turbodownloader.core

The public entry point [com.rarestardev.turbodownloader.core.TurboDownloader], retry and schedule
configuration, and the download orchestration used behind it.

# Package com.rarestardev.turbodownloader.model

Request, batch and schedule value types passed to and returned from the public API.

# Package com.rarestardev.turbodownloader.state

Download identifiers, observable download states, statuses and pause reasons.

# Package com.rarestardev.turbodownloader.listener

Callback interfaces for network waits, notification clicks and scheduled-queue completion.

# Package com.rarestardev.turbodownloader.engine

The chunked HTTP transfer engine and the exceptions it reports.

# Package com.rarestardev.turbodownloader.storage

Room database, entities and stores that persist downloads, chunks and the schedule.
Used internally by the library; not intended to be called by apps.

# Package com.rarestardev.turbodownloader.storage.converter

Room type converters for the download database.

# Package com.rarestardev.turbodownloader.service

Foreground service, notification helper and broadcast receivers used to run downloads in the background.

# Package com.rarestardev.turbodownloader.recevier

Broadcast receivers that open and close the download schedule window and re-arm it after a reboot.

# Package com.rarestardev.turbodownloader.api

Process-wide access to the shared download manager.

# Package com.rarestardev.turbodownloader.app

AndroidX Startup initializer that prepares the library when the app process starts.

# Package com.rarestardev.turbodownloader.utils

Helpers for formatting, file merging, storage destinations, network checks and notifications.
