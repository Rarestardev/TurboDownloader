package com.rarestardev.sample.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rarestardev.sample.R
import com.rarestardev.turbodownloader.model.DownloadProgress
import com.rarestardev.turbodownloader.state.DownloadState
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.storage.DownloadEntity
import com.rarestardev.turbodownloader.utils.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    items: List<DownloadRow>,
    filter: DownloadFilter,
    snackbarHostState: SnackbarHostState,
    onFilterChange: (DownloadFilter) -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenTorrents: () -> Unit,
    onOpenSettings: () -> Unit,
    onAdd: () -> Unit,
    onPause: (DownloadRow) -> Unit,
    onResume: (DownloadRow) -> Unit,
    onCancel: (DownloadRow) -> Unit,
    onRetry: (DownloadRow) -> Unit,
    onOpen: (DownloadRow) -> Unit,
    onDelete: (DownloadRow) -> Unit
) {
    val visible = items.filter { it.status.matches(filter) }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.downloads_title)) },
                actions = {
                    IconButton(onClick = onOpenTorrents) {
                        Icon(
                            Icons.Default.Hub,
                            contentDescription = stringResource(R.string.cd_torrents)
                        )
                    }
                    IconButton(onClick = onOpenSchedule) {
                        Icon(
                            Icons.Default.Schedule,
                            contentDescription = stringResource(R.string.cd_schedule)
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = stringResource(R.string.cd_settings)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAdd,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = stringResource(R.string.cd_add_download)
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadFilter.entries.forEach { value ->
                    FilterChip(
                        selected = value == filter,
                        onClick = { onFilterChange(value) },
                        label = { Text(stringResource(value.labelRes())) }
                    )
                }
            }
            if (visible.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(filter.emptyMessageRes()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(visible, key = { it.id }) { row ->
                        DownloadCard(
                            row = row,
                            onPause = { onPause(row) },
                            onResume = { onResume(row) },
                            onCancel = { onCancel(row) },
                            onRetry = { onRetry(row) },
                            onOpen = { onOpen(row) },
                            onDelete = { onDelete(row) }
                        )
                    }
                }
            }
        }
    }
}

data class DownloadRow(
    val id: String,
    val fileName: String,
    val status: DownloadStatus,
    val progress: DownloadProgress?,
    val totalBytes: Long,
    val fileUri: android.net.Uri?,
    val errorMessage: String?
)

fun toDownloadRow(entity: DownloadEntity, state: DownloadState?): DownloadRow {
    val progress = when (state) {
        is DownloadState.Running -> state.progress
        is DownloadState.Paused -> state.progress
        else -> null
    }
    val status = when (state) {
        is DownloadState.Running -> DownloadStatus.RUNNING
        is DownloadState.Paused -> DownloadStatus.PAUSED
        is DownloadState.Queued -> DownloadStatus.QUEUED
        is DownloadState.Completed -> DownloadStatus.COMPLETED
        is DownloadState.Failed -> DownloadStatus.FAILED
        is DownloadState.Cancelled -> DownloadStatus.CANCELLED
        else -> entity.status
    }
    return DownloadRow(
        id = entity.id,
        fileName = entity.fileName,
        status = status,
        progress = progress,
        totalBytes = progress?.totalBytes?.takeIf { it > 0 } ?: entity.totalBytes,
        fileUri = (state as? DownloadState.Completed)?.fileUri,
        errorMessage = (state as? DownloadState.Failed)?.error?.message
    )
}

@Composable
private fun DownloadCard(
    row: DownloadRow,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val downloaded = row.progress?.downloadBytes ?: 0L
    val total = row.totalBytes
    val fraction = if (row.status == DownloadStatus.COMPLETED) {
        1f
    } else if (total > 0) {
        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val sizeText = when {
        row.status == DownloadStatus.COMPLETED && total > 0 -> FormatUtils.formatBytes(total)
        row.status == DownloadStatus.COMPLETED -> null
        else -> FormatUtils.formatProgressBytes(downloaded, total)
    }
    val speedText = if (row.status == DownloadStatus.RUNNING) {
        FormatUtils.formatBytesPerSecond(row.progress?.speedBytesPerSec ?: 0L)
    } else {
        null
    }
    val etaText = if (row.status == DownloadStatus.RUNNING) {
        val millis = row.progress?.remainingTimeMillis ?: 0L
        if (millis > 0) FormatUtils.formatEta(millis / 1000L) else null
    } else {
        null
    }
    val meta = listOfNotNull(sizeText, speedText, etaText).joinToString("  •  ")

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = fileTypeIcon(row.fileName),
                    contentDescription = stringResource(R.string.cd_file_icon),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = row.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusChip(row.status)
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = statusColor(row.status),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            row.errorMessage?.takeIf { row.status == DownloadStatus.FAILED }?.let { message ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                when (row.status) {
                    DownloadStatus.RUNNING -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Default.Pause, contentDescription = stringResource(R.string.action_pause))
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.action_resume))
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                    DownloadStatus.QUEUED -> {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.action_start))
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                    DownloadStatus.FAILED -> {
                        IconButton(onClick = onRetry) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_retry))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        IconButton(onClick = onOpen) {
                            Icon(Icons.Default.FolderOpen, contentDescription = stringResource(R.string.action_open))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                    else -> {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(status: DownloadStatus) {
    val label = stringResource(
        when (status) {
            DownloadStatus.RUNNING -> R.string.status_running
            DownloadStatus.PAUSED -> R.string.status_paused
            DownloadStatus.QUEUED -> R.string.status_queued
            DownloadStatus.COMPLETED -> R.string.status_completed
            DownloadStatus.FAILED -> R.string.status_failed
            DownloadStatus.CANCELLED -> R.string.status_cancelled
            DownloadStatus.IDLE -> R.string.status_queued
        }
    )
    AssistChip(
        onClick = {},
        enabled = false,
        label = { Text(label) },
        leadingIcon = if (status == DownloadStatus.COMPLETED) {
            { Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else {
            null
        },
        colors = AssistChipDefaults.assistChipColors(
            disabledContainerColor = statusColor(status).copy(alpha = 0.18f),
            disabledLabelColor = statusColor(status),
            disabledLeadingIconContentColor = statusColor(status)
        )
    )
}

@Composable
private fun statusColor(status: DownloadStatus): Color = when (status) {
    DownloadStatus.RUNNING -> MaterialTheme.colorScheme.primary
    DownloadStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
    DownloadStatus.QUEUED -> MaterialTheme.colorScheme.secondary
    DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.primary
    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> MaterialTheme.colorScheme.error
    DownloadStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
}