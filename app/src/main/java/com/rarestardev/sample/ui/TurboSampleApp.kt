package com.rarestardev.sample.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.rarestardev.sample.R
import com.rarestardev.sample.schedule.ScheduleRoute
import com.rarestardev.turbodownloader.core.TurboDownloader
import com.rarestardev.turbodownloader.model.BatchDownloadResult
import com.rarestardev.turbodownloader.model.BatchRejectReason
import com.rarestardev.turbodownloader.state.DownloadId
import kotlinx.coroutines.launch

enum class SampleDestination {
    Downloads,
    Schedule,
    Torrents
}

@Composable
fun TurboSampleApp(
    downloader: TurboDownloader,
    resumeTick: Int,
    chunkCount: Int,
    openScheduleInitially: Boolean,
    onEnsureNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val observerState by downloader.downloadState().collectAsState()
    val allDownloads by downloader.getAllDownloads().collectAsState(emptyList())
    var destination by remember {
        mutableStateOf(if (openScheduleInitially) SampleDestination.Schedule else SampleDestination.Downloads)
    }
    var filter by remember { mutableStateOf(DownloadFilter.ALL) }
    var showAdd by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var hasNotificationPermission by remember { mutableStateOf(false) }
    var maxConcurrent by remember { mutableIntStateOf(downloader.maxConcurrentDownloads) }

    LaunchedEffect(resumeTick) {
        hasNotificationPermission = downloader.hasNotificationPermission()
        maxConcurrent = downloader.maxConcurrentDownloads
    }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    when (destination) {
        SampleDestination.Schedule -> {
            ScheduleRoute(
                downloader = downloader,
                resumeTick = resumeTick,
                onBack = { destination = SampleDestination.Downloads }
            )
        }
        SampleDestination.Torrents -> {
            TorrentRoute(
                onBack = { destination = SampleDestination.Downloads },
                onEnsureNotificationPermission = onEnsureNotificationPermission
            )
        }
        SampleDestination.Downloads -> {
            val rows = allDownloads.map { entity ->
                toDownloadRow(entity, observerState[DownloadId(entity.id)])
            }
            DownloadsScreen(
                items = rows,
                filter = filter,
                snackbarHostState = snackbarHostState,
                onFilterChange = { filter = it },
                onOpenSchedule = { destination = SampleDestination.Schedule },
                onOpenTorrents = { destination = SampleDestination.Torrents },
                onOpenSettings = { showSettings = true },
                onAdd = { showAdd = true },
                onPause = { downloader.pause(DownloadId(it.id)) },
                onResume = { downloader.resume(DownloadId(it.id)) },
                onCancel = { row ->
                    scope.launch {
                        downloader.cancel(DownloadId(row.id))
                        showMessage(resources.getString(R.string.download_cancelled))
                    }
                },
                onRetry = { downloader.resume(DownloadId(it.id)) },
                onOpen = { row ->
                    if (!openDownloadedFile(context, row.fileUri)) {
                        showMessage(resources.getString(R.string.open_unavailable))
                    }
                },
                onDelete = { row ->
                    scope.launch {
                        if (row.status == com.rarestardev.turbodownloader.state.DownloadStatus.COMPLETED) {
                            downloader.removeDownloadFile(DownloadId(row.id), true)
                        } else {
                            downloader.cancel(DownloadId(row.id))
                        }
                        showMessage(resources.getString(R.string.download_removed))
                    }
                }
            )
        }
    }

    if (showAdd) {
        AddDownloadSheet(
            chunkCount = chunkCount,
            onDismiss = { showAdd = false },
            onStartNow = { urls, fileName ->
                onEnsureNotificationPermission()
                showAdd = false
                scope.launch {
                    showMessage(resources.getString(R.string.download_starting))
                    if (urls.size == 1) {
                        val id = downloader.startDownload(urls.single(), fileName)
                        showMessage(
                            resources.getString(
                                if (id != null) R.string.download_started else R.string.download_not_started
                            )
                        )
                    } else {
                        // Several links: one batch, one network wait, ids in the same order.
                        val result = downloader.startDownloads(urls)
                        val noNetwork = result.rejected.any { it.reason == BatchRejectReason.NO_NETWORK }
                        showMessage(
                            if (noNetwork) {
                                resources.getString(R.string.download_not_started)
                            } else {
                                batchMessage(context, R.string.batch_started, result)
                            }
                        )
                    }
                }
            },
            onAddToQueue = { urls, fileName ->
                showAdd = false
                scope.launch {
                    if (urls.size == 1) {
                        downloader.addToQueues(urls.single(), fileName)
                        showMessage(resources.getString(R.string.download_queued))
                    } else {
                        val result = downloader.addAllToQueues(urls)
                        showMessage(batchMessage(context, R.string.batch_queued, result))
                    }
                }
            },
            onMessage = { showMessage(it) }
        )
    }

    if (showSettings) {
        SettingsSheet(
            maxConcurrent = maxConcurrent,
            chunkCount = chunkCount,
            notificationsGranted = hasNotificationPermission,
            onMaxConcurrentChange = { count ->
                downloader.maxConcurrentDownloads = count
                maxConcurrent = count
            },
            onRequestNotifications = {
                onEnsureNotificationPermission()
                hasNotificationPermission = downloader.hasNotificationPermission()
            },
            onDismiss = { showSettings = false }
        )
    }
}

/** "N added" plus, when links were skipped, which ones and why (1-based line numbers). */
private fun batchMessage(context: Context, @StringRes summary: Int, result: BatchDownloadResult): String {
    val text = context.getString(summary, result.accepted.size, result.items.size)
    if (result.rejected.isEmpty()) return text
    val skipped = result.rejected.joinToString { "#${it.index + 1} ${it.reason.name.lowercase()}" }
    return text + " " + context.getString(R.string.batch_skipped, skipped)
}