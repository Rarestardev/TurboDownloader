package com.rarestardev.sample.ui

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
import com.rarestardev.sample.R
import com.rarestardev.sample.schedule.ScheduleRoute
import com.rarestardev.turbodownloader.core.TurboDownloader
import com.rarestardev.turbodownloader.state.DownloadId
import kotlinx.coroutines.launch

enum class SampleDestination {
    Downloads,
    Schedule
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
                onOpenSettings = { showSettings = true },
                onAdd = { showAdd = true },
                onPause = { downloader.pause(DownloadId(it.id)) },
                onResume = { downloader.resume(DownloadId(it.id)) },
                onCancel = { row ->
                    scope.launch {
                        downloader.cancel(DownloadId(row.id))
                        showMessage(context.getString(R.string.download_cancelled))
                    }
                },
                onRetry = { downloader.resume(DownloadId(it.id)) },
                onOpen = { row ->
                    if (!openDownloadedFile(context, row.fileUri)) {
                        showMessage(context.getString(R.string.open_unavailable))
                    }
                },
                onDelete = { row ->
                    scope.launch {
                        if (row.status == com.rarestardev.turbodownloader.state.DownloadStatus.COMPLETED) {
                            downloader.removeDownloadFile(DownloadId(row.id), true)
                        } else {
                            downloader.cancel(DownloadId(row.id))
                        }
                        showMessage(context.getString(R.string.download_removed))
                    }
                }
            )
        }
    }

    if (showAdd) {
        AddDownloadSheet(
            chunkCount = chunkCount,
            onDismiss = { showAdd = false },
            onStartNow = { url, fileName ->
                onEnsureNotificationPermission()
                showAdd = false
                scope.launch {
                    showMessage(context.getString(R.string.download_starting))
                    val id = downloader.startDownload(url, fileName)
                    showMessage(
                        context.getString(
                            if (id != null) R.string.download_started else R.string.download_not_started
                        )
                    )
                }
            },
            onAddToQueue = { url, fileName ->
                showAdd = false
                scope.launch {
                    downloader.addToQueues(url, fileName)
                    showMessage(context.getString(R.string.download_queued))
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