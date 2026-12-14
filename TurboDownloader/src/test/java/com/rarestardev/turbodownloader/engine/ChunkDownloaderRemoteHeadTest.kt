package com.rarestardev.turbodownloader.engine

import android.content.Context
import com.rarestardev.turbodownloader.storage.DownloadDao
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The HEAD lookup also reports what is needed to name a file the caller did not name. */
class ChunkDownloaderRemoteHeadTest {

    private fun downloader(vararg headers: Pair<String, String>) = ChunkDownloader(
        mockk<DownloadDao>(relaxed = true),
        mockk<Context>(relaxed = true),
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .body(ByteArray(0).toResponseBody())
                    .build()
            }
            .build()
    )

    @Test
    fun headReturnsContentDispositionContentTypeAndFinalUrl() = runBlocking {
        val head = downloader(
            "Content-Length" to "42",
            "Content-Disposition" to "attachment; filename=\"a.zip\"",
            "Content-Type" to "application/zip"
        ).fetchRemoteHead("https://example.com/get?id=1")

        assertEquals(42L, head.info.size)
        assertEquals("attachment; filename=\"a.zip\"", head.contentDisposition)
        assertEquals("application/zip", head.contentType)
        assertEquals("https://example.com/get?id=1", head.finalUrl)
    }

    @Test
    fun missingHeadersAreNull() = runBlocking {
        val head = downloader().fetchRemoteHead("https://example.com/a.bin")
        assertNull(head.contentDisposition)
        assertNull(head.contentType)
        assertEquals(-1L, head.info.size)
    }

    @Test
    fun fetchRemoteInfoStillReturnsTheSameInfo() = runBlocking {
        val info = downloader("Content-Length" to "7", "ETag" to "\"x\"")
            .fetchRemoteInfo("https://example.com/a.bin")
        assertEquals(7L, info.size)
        assertEquals("\"x\"", info.etag)
    }
}
