package com.rarestardev.sample

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import com.rarestardev.sample.ui.TurboSampleApp
import com.rarestardev.sample.ui.theme.MDMTurboTheme
import com.rarestardev.turbodownloader.core.TurboDownloader
import com.rarestardev.turbodownloader.listener.DownloadNotificationListener
import com.rarestardev.turbodownloader.listener.NetworkConnectionListener
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.utils.StoragePermissionChecker
import androidx.core.graphics.toColorInt
import androidx.core.graphics.drawable.toDrawable

class MainActivity : ComponentActivity() {

    private lateinit var downloader: TurboDownloader
    private var resumeTick by mutableIntStateOf(0)
    private val chunkCount = 8

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable("#0D1117".toColorInt().toDrawable())

        downloader = TurboDownloader.Builder(this)
            .setThread(chunkCount)
            .setAutoThreading(true)
            .setShowFormatter(true)
            .build()
        if (downloader.scheduleEnabled) {
            downloader.reconcileSchedule()
        }
        downloader.setScheduledQueueFinishedListener {
            finishAndRemoveTask()
        }
        downloader.setNotificationListener(object : DownloadNotificationListener {
            override fun onNotificationClick(downloadId: DownloadId) {
                startActivity(
                    Intent(this@MainActivity, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                )
            }
        })
        downloader.setNetworkConnectionListener(object : NetworkConnectionListener {
            override fun onRetry(attempt: Int, maxRetries: Int, delayMs: Long) = Unit
            override fun onInternetAvailable() = Unit
            override fun onInternetFailed() = Unit
        })

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            MDMTurboTheme {
                TurboSampleApp(
                    downloader = downloader,
                    resumeTick = resumeTick,
                    chunkCount = chunkCount,
                    openScheduleInitially = intent.getBooleanExtra("open_schedule", false),
                    onEnsureNotificationPermission = { requestNotificationPermissionIfNeeded() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        if (downloader.scheduleEnabled) {
            downloader.reconcileSchedule()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::downloader.isInitialized) {
            downloader.release()
        }
    }

    /**
     * Notifications are optional: a download still starts without them.
     * The permission is read at click time, not from a stale Compose state.
     */
    private fun requestNotificationPermissionIfNeeded() {
        // Below Android 10 the library saves into Download with the legacy storage permission,
        // which only the host app can request. Without it the finished download cannot be saved.
        if (!StoragePermissionChecker.hasStoragePermission(this)) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                101
            )
            return
        }
        if (downloader.hasNotificationPermission()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                100
            )
        }
    }
}