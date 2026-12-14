package com.rarestardev.turbodownloader

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.rarestardev.turbodownloader.core.TurboDownloader
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.state.DownloadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Names chosen by the library when startDownload / addToQueues get no file name, and
 * removeDownloadFile(withFile = true), against a tiny HTTP server on the device itself (no
 * internet needed). Uses the real MimeTypeMap and MediaStore.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class FileNameResolutionTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val createdUris = mutableListOf<Uri>()
    private lateinit var server: ServerSocket
    private lateinit var downloader: TurboDownloader
    private val body = ByteArray(64 * 1024) { (it % 251).toByte() }
    private val stamp = System.currentTimeMillis()

    /** path -> extra response headers. */
    private val routes: Map<String, List<String>> = mapOf(
        "/files/plain-$stamp.bin" to listOf("Content-Type: application/octet-stream"),
        "/files/enc%20name-$stamp.txt" to listOf("Content-Type: text/plain"),
        "/get-$stamp" to listOf(
            "Content-Type: application/octet-stream",
            "Content-Disposition: attachment; filename=\"served-$stamp.dat\""
        ),
        "/persian-$stamp" to listOf(
            "Content-Type: application/octet-stream",
            "Content-Disposition: attachment; filename*=UTF-8''%D9%81%DB%8C%D9%84%D9%85-$stamp.dat"
        ),
        "/noext-$stamp" to listOf("Content-Type: application/pdf"),
        "/dir/?id=$stamp" to listOf("Content-Type: application/octet-stream"),
        "/queued-$stamp.bin" to listOf("Content-Type: application/octet-stream")
    )

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { serve(socket) } }
            }
        }
        downloader = TurboDownloader.Builder(context).setThread(2).build()
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
        createdUris.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
    }

    @Test
    fun nameFromUrlWhenServerSendsNone() = runBlocking {
        assertEquals("plain-$stamp.bin", savedNameOf("/files/plain-$stamp.bin"))
    }

    @Test
    fun nameFromUrlIsPercentDecoded() = runBlocking {
        assertEquals("enc name-$stamp.txt", savedNameOf("/files/enc%20name-$stamp.txt"))
    }

    @Test
    fun nameFromContentDisposition() = runBlocking {
        assertEquals("served-$stamp.dat", savedNameOf("/get-$stamp"))
    }

    @Test
    fun persianNameFromContentDispositionExtendedValue() = runBlocking {
        assertEquals("\u0641\u06CC\u0644\u0645-$stamp.dat", savedNameOf("/persian-$stamp"))
    }

    @Test
    fun extensionFromContentTypeWhenNameHasNone() = runBlocking {
        assertEquals("noext-$stamp.pdf", savedNameOf("/noext-$stamp"))
    }

    @Test
    fun queryStringIsNeverPartOfTheName() = runBlocking {
        val name = savedNameOf("/dir/?id=$stamp")
        assertTrue(name, !name.contains('?') && !name.contains('='))
    }

    @Test
    fun explicitNameIsUsedAsGiven() = runBlocking {
        val id = requireValue(downloader.startDownload(url("/files/plain-$stamp.bin"), "mine-$stamp.bin"))
        assertEquals("mine-$stamp.bin", displayName(awaitCompleted(id)))
    }

    @Test
    fun addToQueuesWithoutNameUsesTheUrlName() = runBlocking {
        val id = downloader.addToQueues(url("/queued-$stamp.bin"))
        downloader.resume(id)
        assertEquals("queued-$stamp.bin", displayName(awaitCompleted(id)))
    }

    @Test
    fun removeDownloadFileWithFileDeletesTheSavedFile() = runBlocking {
        val id = requireValue(downloader.startDownload(url("/files/plain-$stamp.bin"), "rm-$stamp.bin"))
        val done = awaitCompleted(id)
        val uri = requireValue(done.fileUri)
        assertTrue(exists(uri))

        downloader.removeDownloadFile(id, withFile = true)

        withTimeout(10_000) { while (exists(uri) || downloader.downloadState().value.containsKey(id)) delay(100) }
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun savedNameOf(path: String): String {
        val id = requireValue(downloader.startDownload(url(path)))
        return displayName(awaitCompleted(id))
    }

    private fun url(path: String) = "http://127.0.0.1:${server.localPort}$path"

    private suspend fun awaitCompleted(id: DownloadId): DownloadState.Completed {
        val state = withTimeout(60_000) {
            downloader.downloadState().first { states ->
                states[id] is DownloadState.Completed || states[id] is DownloadState.Failed
            }[id]
        }
        if (state is DownloadState.Failed) throw AssertionError("download failed", state.error)
        return (state as DownloadState.Completed).also { it.fileUri?.let(createdUris::add) }
    }

    private fun displayName(done: DownloadState.Completed): String {
        val uri = requireValue(done.fileUri)
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
            assertTrue(it.moveToFirst())
            return it.getString(0)
        }
    }

    private fun exists(uri: Uri): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { it.count > 0 } ?: false
    }.getOrDefault(false)

    private fun <T : Any> requireValue(value: T?): T {
        assertNotNull(value)
        return value!!
    }

    /** Minimal HTTP/1.1 server: HEAD, GET and single-range GET (206), connection closed per request. */
    private fun serve(socket: Socket) = socket.use {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = reader.readLine() ?: return@use
        val headers = HashMap<String, String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':').trim()
        }
        val method = requestLine.substringBefore(' ')
        val path = requestLine.substringAfter(' ').substringBefore(' ')
        val extra = routes[path]
        val out = socket.getOutputStream()
        if (extra == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return@use
        }
        val range = headers["range"]?.removePrefix("bytes=")?.split('-')
        val start = range?.getOrNull(0)?.toIntOrNull() ?: 0
        val end = (range?.getOrNull(1)?.toIntOrNull() ?: (body.size - 1)).coerceAtMost(body.size - 1)
        val status = if (range != null) "206 Partial Content" else "200 OK"
        val length = if (range != null) end - start + 1 else body.size
        val head = StringBuilder("HTTP/1.1 $status\r\n")
        extra.forEach { head.append(it).append("\r\n") }
        head.append("Accept-Ranges: bytes\r\nETag: \"v1\"\r\nContent-Length: $length\r\n")
        if (range != null) head.append("Content-Range: bytes $start-$end/${body.size}\r\n")
        head.append("Connection: close\r\n\r\n")
        out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
        if (method != "HEAD") out.write(body, if (range != null) start else 0, length)
        out.flush()
    }
}
