package com.rarestardev.turbodownloader.core

import android.content.Context
import android.content.ContentResolver
import android.net.Uri
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.state.DownloadState
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.storage.DownloadDao
import com.rarestardev.turbodownloader.storage.DownloadEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * removeCompleted used to cast (fileUri ?: "") to Uri, which threw ClassCastException on the
 * library's IO thread whenever the completed state had no Uri.
 */
class DownloadManagerRemoveCompletedTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val id = DownloadId("download-1")
    private val dao = mockk<DownloadDao>(relaxed = true)
    private val resolver = mockk<ContentResolver>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var manager: DownloadManager
    private val uncaught = mutableListOf<Throwable>()
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        every { context.applicationContext } returns context
        every { context.filesDir } returns tmp.root
        every { context.contentResolver } returns resolver
        coEvery { dao.getDownload(id.value) } returns DownloadEntity(
            id = id.value,
            url = "https://example.com/a.mp4",
            fileName = "a.mp4",
            totalBytes = 10,
            chunkCount = 1,
            status = DownloadStatus.COMPLETED
        )
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> synchronized(uncaught) { uncaught += e } }
        manager = DownloadManager(dao, scope, context)
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
    }

    @Suppress("UNCHECKED_CAST")
    private fun setState(state: DownloadState) {
        val field = DownloadManager::class.java.getDeclaredField("_state").apply { isAccessible = true }
        (field.get(manager) as MutableStateFlow<Map<DownloadId, DownloadState>>).value = mapOf(id to state)
    }

    @Test
    fun nullUriStillRemovesTheRecordAndDoesNotCrash() {
        setState(DownloadState.Completed(id, fileUri = null))

        manager.removeCompleted(id, deleteFile = true)

        coVerify(timeout = 5_000) { dao.deleteDownload(id.value) }
        coVerify(timeout = 5_000) { dao.deleteChunks(id.value) }
        // The coroutine ends with stopServiceIfIdle(), after the file step.
        verify(timeout = 5_000) { context.stopService(any()) }
        verify(exactly = 0) { resolver.delete(any<Uri>(), any(), any()) }
        assertTrue("unexpected crash: $uncaught", synchronized(uncaught) { uncaught.isEmpty() })
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun nullUriWithoutDeleteFileKeepsWorking() {
        setState(DownloadState.Completed(id, fileUri = null))

        manager.removeCompleted(id, deleteFile = false)

        coVerify(timeout = 5_000) { dao.deleteDownload(id.value) }
        verify(timeout = 5_000) { context.stopService(any()) }
        assertTrue(synchronized(uncaught) { uncaught.isEmpty() })
    }

    @Test
    fun knownUriIsDeletedThroughTheContentResolver() {
        val uri = mockk<Uri>(relaxed = true)
        every { resolver.delete(uri, null, null) } returns 1
        setState(DownloadState.Completed(id, fileUri = uri))

        manager.removeCompleted(id, deleteFile = true)

        verify(timeout = 5_000) { resolver.delete(uri, null, null) }
        coVerify { dao.deleteDownload(id.value) }
    }

    @Test
    fun securityExceptionWhileDeletingIsSwallowed() {
        val uri = mockk<Uri>(relaxed = true)
        every { resolver.delete(uri, null, null) } throws SecurityException("denied")
        setState(DownloadState.Completed(id, fileUri = uri))

        manager.removeCompleted(id, deleteFile = true)

        verify(timeout = 5_000) { context.stopService(any()) }
        assertTrue(synchronized(uncaught) { uncaught.isEmpty() })
    }
}
