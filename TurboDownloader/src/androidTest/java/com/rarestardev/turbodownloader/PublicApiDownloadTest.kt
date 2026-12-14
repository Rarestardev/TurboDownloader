package com.rarestardev.turbodownloader

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.rarestardev.turbodownloader.core.TurboDownloader
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.state.DownloadState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * End-to-end downloads through the public API on a real device or emulator: a download in
 * the `Download` root, one in a Persian `destinationSubfolder`, and pause/resume.
 *
 * Works on every API level. Below Android 10 it also checks the legacy storage path
 * (`WRITE_EXTERNAL_STORAGE` + `Environment.getExternalStoragePublicDirectory`).
 *
 * Needs internet access to dl.google.com; the tests are skipped when it is not reachable.
 * Every file written here is deleted again.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class PublicApiDownloadTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val stamp = System.currentTimeMillis()
    private val createdUris = mutableListOf<Uri>()
    private val createdFiles = mutableListOf<File>()
    private lateinit var downloader: TurboDownloader

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
        assumeTrue("dl.google.com is not reachable", remoteSize(SMALL_URL) > 0)
        downloader = TurboDownloader.Builder(context).setThread(4).build()
    }

    @After
    fun tearDown() {
        createdUris.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
        createdFiles.forEach { file ->
            file.delete()
            // Remove the empty test folders again (deepest first).
            var dir = file.parentFile
            while (dir != null && dir != downloadsDir() && dir.list()?.isEmpty() == true) {
                dir.delete()
                dir = dir.parentFile
            }
        }
    }

    @Test
    fun downloadToDownloadRoot() = runBlocking {
        val name = "td-root-$stamp.zip"
        val id = requireValue(downloader.startDownload(SMALL_URL, name))
        val done = awaitCompleted(id)
        assertSaved(done, name, subfolder = null, expectedSize = remoteSize(SMALL_URL))
    }

    @Test
    fun downloadToPersianSubfolder() = runBlocking {
        val name = "td-sub-$stamp.zip"
        val subfolder = "روناک فیلم/تست-$stamp"
        val id = requireValue(downloader.startDownload(SMALL_URL, name, subfolder))
        val done = awaitCompleted(id)
        assertSaved(done, name, subfolder, expectedSize = remoteSize(SMALL_URL))
    }

    @Test
    fun pauseAndResumeContinuesFromSavedBytes() = runBlocking {
        val name = "td-pause-$stamp.zip"
        val id = requireValue(downloader.startDownload(LARGE_URL, name))

        withTimeout(TIMEOUT_MILLIS) {
            downloader.downloadState().first { states ->
                val state = states[id]
                state is DownloadState.Running && state.progress.downloadBytes > 1_000_000
            }
        }
        downloader.pause(id)
        val paused = withTimeout(TIMEOUT_MILLIS) {
            downloader.downloadState().first { it[id] is DownloadState.Paused }[id] as DownloadState.Paused
        }
        val pausedBytes = paused.progress.downloadBytes
        assertTrue("paused before any byte was saved", pausedBytes > 0)

        // Nothing may be transferred while paused.
        Thread.sleep(3_000)
        assertTrue(downloader.downloadState().value[id] is DownloadState.Paused)

        downloader.resume(id)
        val resumed = withTimeout(TIMEOUT_MILLIS) {
            downloader.downloadState().first { it[id] is DownloadState.Running }[id] as DownloadState.Running
        }
        assertTrue(
            "resume restarted from zero (${resumed.progress.downloadBytes} < $pausedBytes)",
            resumed.progress.downloadBytes >= pausedBytes
        )

        val done = awaitCompleted(id)
        assertSaved(done, name, subfolder = null, expectedSize = remoteSize(LARGE_URL))
    }

    private suspend fun awaitCompleted(id: DownloadId): DownloadState.Completed {
        val state = withTimeout(TIMEOUT_MILLIS) {
            downloader.downloadState().first { states ->
                states[id] is DownloadState.Completed || states[id] is DownloadState.Failed
            }[id]
        }
        if (state is DownloadState.Failed) throw AssertionError("download failed", state.error)
        return state as DownloadState.Completed
    }

    private fun assertSaved(
        done: DownloadState.Completed,
        name: String,
        subfolder: String?,
        expectedSize: Long
    ) {
        val uri = requireValue(done.fileUri)
        createdUris += uri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val expectedPath = Environment.DIRECTORY_DOWNLOADS + "/" + (subfolder?.let { "$it/" } ?: "")
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Downloads.RELATIVE_PATH, MediaStore.Downloads.SIZE),
                null, null, null
            )!!.use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(expectedPath, cursor.getString(0))
                assertEquals(expectedSize, cursor.getLong(1))
            }
        } else {
            val dir = subfolder?.let { File(downloadsDir(), it) } ?: downloadsDir()
            val file = File(dir, name)
            createdFiles += file
            assertTrue("missing $file", file.isFile)
            assertEquals(expectedSize, file.length())
        }
    }

    @Suppress("DEPRECATION")
    private fun downloadsDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    private fun <T : Any> requireValue(value: T?): T {
        assertNotNull(value)
        return value!!
    }

    private fun remoteSize(url: String): Long = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "HEAD"
        // Uncompressed size, like the library (Android's HttpURLConnection asks for gzip otherwise).
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            if (connection.responseCode == 200) connection.contentLengthLong else -1L
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(-1L)

    private companion object {
        /** About 8 MB, supports range requests. */
        const val SMALL_URL = "https://dl.google.com/android/repository/platform-tools-latest-windows.zip"

        /** About 58 MB, supports range requests. */
        const val LARGE_URL = "https://dl.google.com/android/repository/build-tools_r34-windows.zip"

        const val TIMEOUT_MILLIS = 300_000L
    }
}
