package com.rarestardev.sample.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rarestardev.sample.R
import com.rarestardev.turbodownloader.torrent.TorrentDownloadStatus
import com.rarestardev.turbodownloader.torrent.TorrentState
import com.rarestardev.turbodownloader.torrent.TurboTorrent
import com.rarestardev.turbodownloader.utils.FormatUtils
import kotlinx.coroutines.launch

/** Folder inside Download used by the sample for every torrent. */
private const val TORRENT_SUBFOLDER = "TurboDownloader/Torrents"

/**
 * Sample torrent screen: add a magnet link, a .torrent URL or a .torrent file, then watch
 * progress and pause, resume, cancel or remove each torrent. Finished files are saved in
 * Download/TurboDownloader/Torrents.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentRoute(onBack: () -> Unit, onEnsureNotificationPermission: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // The native libraries are added by the app (see app/build.gradle.kts); without them build() throws.
    val torrent = remember { runCatching { TurboTorrent.Builder(context).build() }.getOrNull() }
    var input by remember { mutableStateOf("") }

    fun show(message: String) {
        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(message) }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && torrent != null) {
            runCatching { torrent.addTorrentUri(uri, TORRENT_SUBFOLDER) }
                .onSuccess { show(resources.getString(R.string.torrent_added)) }
                .onFailure { show(resources.getString(R.string.torrent_add_failed, it.message ?: "")) }
        }
    }

    BackHandler(onBack = onBack)
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.torrent_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.torrent_back))
                    }
                }
            )
        }
    ) { padding ->
        if (torrent == null) {
            Text(
                stringResource(R.string.torrent_unavailable),
                modifier = Modifier.padding(padding).padding(16.dp)
            )
            return@Scaffold
        }
        val states by torrent.torrentState().collectAsState()
        Column(
            modifier = Modifier.padding(padding).padding(horizontal = 16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text(stringResource(R.string.torrent_input_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = input.isNotBlank(),
                    onClick = {
                        onEnsureNotificationPermission()
                        val text = input.trim()
                        scope.launch {
                            runCatching {
                                if (text.startsWith("magnet:", ignoreCase = true)) {
                                    torrent.addMagnet(text, TORRENT_SUBFOLDER)
                                } else {
                                    torrent.addTorrentUrl(text, TORRENT_SUBFOLDER)
                                }
                            }.onSuccess {
                                input = ""
                                show(resources.getString(R.string.torrent_added))
                            }.onFailure { show(resources.getString(R.string.torrent_add_failed, it.message ?: "")) }
                        }
                    }
                ) { Text(stringResource(R.string.torrent_add)) }
                OutlinedButton(onClick = {
                    onEnsureNotificationPermission()
                    pickFile.launch("application/x-bittorrent")
                }) { Text(stringResource(R.string.torrent_pick_file)) }
            }
            if (states.isEmpty()) {
                Text(stringResource(R.string.torrent_empty), style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(states.values.toList(), key = { it.id }) { state ->
                    TorrentCard(
                        state = state,
                        onPause = { torrent.pause(state.id) },
                        onResume = { torrent.resume(state.id) },
                        onCancel = { torrent.cancel(state.id) },
                        onRemove = { torrent.remove(state.id, false) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TorrentCard(
    state: TorrentState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(state.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text(
                stringResource(
                    R.string.torrent_progress,
                    state.status.name.lowercase(),
                    FormatUtils.formatProgressBytes(state.downloadedBytes, state.totalBytes),
                    FormatUtils.formatBytesPerSecond(state.downloadSpeedBytesPerSec),
                    state.peers,
                    state.seeds,
                    if (state.remainingTimeMillis > 0) FormatUtils.formatEta(state.remainingTimeMillis / 1000) else "--"
                ),
                style = MaterialTheme.typography.bodySmall
            )
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row {
                when (state.status) {
                    TorrentDownloadStatus.PAUSED, TorrentDownloadStatus.FAILED -> IconButton(onClick = onResume) {
                        Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.action_resume))
                    }
                    TorrentDownloadStatus.COMPLETED, TorrentDownloadStatus.SAVING -> Unit
                    else -> IconButton(onClick = onPause) {
                        Icon(Icons.Default.Pause, contentDescription = stringResource(R.string.action_pause))
                    }
                }
                if (state.status == TorrentDownloadStatus.COMPLETED) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                    }
                } else if (state.status != TorrentDownloadStatus.SAVING) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    }
}
