package com.rarestardev.sample

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.rarestardev.sample.schedule.ScheduleRoute
import com.rarestardev.sample.ui.theme.MDMTurboTheme
import com.rarestardev.turbodownloader.core.TurboDownloader
import com.rarestardev.turbodownloader.listener.DownloadNotificationListener
import com.rarestardev.turbodownloader.listener.NetworkConnectionListener
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.state.DownloadState
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.storage.DownloadEntity
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var downloader: TurboDownloader
    private var resumeTick by mutableIntStateOf(0)

    @SuppressLint("ObsoleteSdkInt")
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        /*val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "MDM Turbo"
        )
        dir.mkdirs()*/

        downloader = TurboDownloader.Builder(this)
            .setThread(8)
//            .setDir(dir)
            .setAutoThreading(true)
            .build()
        if (downloader.scheduleEnabled) {
            downloader.reconcileSchedule()
        }
        downloader.setScheduledQueueFinishedListener {
            finishAndRemoveTask()
        }

        enableEdgeToEdge()

        setContent {
            MDMTurboTheme {
                MainUiScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onDestroy() {
        super.onDestroy()
        downloader.release()
    }

    @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter", "InlinedApi")
    @Composable
    private fun MainUiScreen() {
        val scope = rememberCoroutineScope()
        val observerState by downloader.downloadState().collectAsState()
        val allDownloads by downloader.getAllDownloads().collectAsState(emptyList())
        val queuedList by downloader.queuedListDownload().collectAsState(emptyList())
        var hasPermission by remember { mutableStateOf(false) }
        var urlAddressState by remember { mutableStateOf("") }
        var showSchedule by remember {
            mutableStateOf(intent.getBooleanExtra("open_schedule", false))
        }

        if (showSchedule) {
            ScheduleRoute(
                downloader = downloader,
                resumeTick = resumeTick,
                onBack = { showSchedule = false }
            )
            return
        }

        // Re-read on every onResume so a permission granted in the dialog or in Settings is seen.
        LaunchedEffect(resumeTick) {
            hasPermission = downloader.hasNotificationPermission()
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background
        ) { paddingValues ->
            Column(
                modifier = Modifier.padding(paddingValues),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(36.dp))

                Icon(
                    imageVector = Icons.Default.Downloading,
                    contentDescription = null,
                    modifier = Modifier.size(60.dp)
                )

                TextButton(onClick = { showSchedule = true }) {
                    Icon(Icons.Default.Schedule, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.schedule_open))
                }

                var concurrentDownloads by remember {
                    mutableIntStateOf(downloader.maxConcurrentDownloads)
                }
                Text(stringResource(R.string.concurrent_downloads, concurrentDownloads))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..5).forEach { count ->
                        TextButton(onClick = {
                            downloader.maxConcurrentDownloads = count
                            concurrentDownloads = count
                        }) {
                            Text(if (count == concurrentDownloads) "[$count]" else count.toString())
                        }
                    }
                }

                OutlinedTextField(
                    value = urlAddressState,
                    onValueChange = { urlAddressState = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    label = { Text(stringResource(R.string.download_now)) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Default.ArrowForward,
                            contentDescription = "null",
                            modifier = Modifier.clickable {
                                scope.launch {
                                    val url = urlAddressState.trim()
                                    if (url.isEmpty()) {
                                        Toast.makeText(
                                            this@MainActivity,
                                            "Paste address to field...",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@launch
                                    }
                                    // Notifications are optional: the download runs without them.
                                    // Read the permission now instead of a cached Compose state, ask
                                    // for it if missing, and never let it block the start.
                                    hasPermission = downloader.hasNotificationPermission()
                                    if (!hasPermission &&
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                    ) {
                                        ActivityCompat.requestPermissions(
                                            this@MainActivity,
                                            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                                            100
                                        )
                                    }
                                    urlAddressState = ""
                                    Toast.makeText(
                                        this@MainActivity,
                                        getString(R.string.download_starting),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    // startDownload checks the connection first and returns null
                                    // when it gives up, so only report a start when it enqueued.
                                    val id = downloader.startDownload(url)
                                    Toast.makeText(
                                        this@MainActivity,
                                        getString(
                                            if (id != null) R.string.download_started
                                            else R.string.download_not_started
                                        ),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                )

                Spacer(Modifier.height(36.dp))

                TextButton(
                    onClick = {
                        scope.launch {
                            if (urlAddressState.isNotEmpty()) {
                                downloader.addToQueues(urlAddressState)
                                urlAddressState = ""
                                Toast.makeText(
                                    this@MainActivity,
                                    getString(R.string.queue_held),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.add_to_queue))
                }

                Spacer(Modifier.height(36.dp))

                if (allDownloads.isNotEmpty()) {
                    Text("Downloads")

                    LazyColumn(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(allDownloads) { entity ->
                            val state = observerState[DownloadId(entity.id)]
                            DownloadItem(
                                entity = entity,
                                state = state,
                                onPause = { downloader.pause(DownloadId(entity.id)) },
                                onResume = { downloader.resume(DownloadId(entity.id)) },
                                onCancel = { scope.launch { downloader.cancel(DownloadId(entity.id)) } },
                                onRemove = {
                                    downloader.removeDownloadFile(
                                        DownloadId(entity.id),
                                        true
                                    )
                                }
                            )
                        }

                        items(queuedList) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(it.fileName)
                                Text(stringResource(R.string.queue_held))
                                TextButton(onClick = { downloader.resume(DownloadId(it.id)) }) {
                                    Text(stringResource(R.string.start_queued))
                                }
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No downloads item"
                        )
                    }
                }
            }
        }

        notificationClickHandler()
        networkConnection()
    }

    private fun notificationClickHandler() {
        downloader.setNotificationListener(object : DownloadNotificationListener {
            override fun onNotificationClick(downloadId: DownloadId) {
                val intent = Intent(this@MainActivity, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
                }

                startActivity(intent)
            }
        })
    }

    private fun networkConnection() {
        downloader.setNetworkConnectionListener(
            object : NetworkConnectionListener {
                override fun onRetry(
                    attempt: Int,
                    maxRetries: Int,
                    delayMs: Long
                ) {
                    println("تلاش $attempt از $maxRetries – اینترنت قطع است")
                }

                override fun onInternetAvailable() {
                    println("اینترنت وصل شد، دانلود شروع می‌شود...")
                }

                override fun onInternetFailed() {
                    println("دانلود ناموفق: اتصال برقرار نشد")
                }

            }
        )
    }

    @Composable
    private fun DownloadItem(
        entity: DownloadEntity,
        state: DownloadState?,
        onRemove: () -> Unit,
        onPause: () -> Unit,
        onResume: () -> Unit,
        onCancel: () -> Unit
    ) {
        val progress = when (state) {
            is DownloadState.Running -> state.progress.percent
            is DownloadState.Paused -> state.progress.percent
            is DownloadState.Completed -> 100
            else -> 0
        }

        val downloaded = when (state) {
            is DownloadState.Running -> state.progress.downloadBytes
            else -> 0L
        }

        val speed = when (state) {
            is DownloadState.Running -> state.progress.speedBytesPerSec.toSpeedString()
            else -> "0 KB"
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .background(
                    color = Color.DarkGray,
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when (state) {
                    is DownloadState.Running -> Icons.Default.Downloading
                    is DownloadState.Paused -> Icons.Default.Pause
                    is DownloadState.Completed -> Icons.Default.Check
                    is DownloadState.Failed -> Icons.Default.Error
                    else -> Icons.Default.HourglassEmpty
                },
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(32.dp)
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(entity.fileName, color = Color.White)

                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                )

                Text(
                    text = "$progress% • ${formatSize(downloaded)} / ${formatSize(entity.totalBytes)} • $speed • ${entity.status.name}",
                    color = Color.LightGray,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.width(12.dp))

            // Pause / Resume / Cancel
            when (entity.status) {
                DownloadStatus.QUEUED -> {
                    IconButton(onClick = onResume) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "Start",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onPause) {
                        Icon(
                            Icons.Default.Pause,
                            contentDescription = "Pause",
                            tint = Color.White
                        )
                    }
                }

                DownloadStatus.RUNNING -> {
                    IconButton(onClick = onPause) {
                        Icon(
                            Icons.Default.Pause,
                            contentDescription = "Pause",
                            tint = Color.White
                        )
                    }
                }

                DownloadStatus.PAUSED -> {
                    IconButton(onClick = onResume) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                    }
                }

                DownloadStatus.FAILED -> {
                    IconButton(onClick = onResume) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                    }
                }

                else -> {}
            }

            IconButton(onClick = onCancel) {
                Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
            }

            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Delete, contentDescription = null, tint = Color.Red)
            }
        }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var size = bytes.toDouble()
        var index = 0

        while (size >= 1024 && index < units.lastIndex) {
            size /= 1024
            index++
        }
        return "%.2f %s".format(size, units[index])
    }

    private fun Long.toSpeedString(): String {
        val kb = this / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1 -> "%.2f MB/s".format(mb)
            else -> "%.0f KB/s".format(kb)
        }
    }
}