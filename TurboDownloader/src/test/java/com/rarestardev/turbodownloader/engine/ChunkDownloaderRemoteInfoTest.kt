package com.rarestardev.turbodownloader.engine

import android.content.Context
import com.rarestardev.turbodownloader.storage.DownloadDao
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The HEAD lookup must ask for the uncompressed representation. With OkHttp's default
 * `Accept-Encoding: gzip`, servers such as dl.google.com report the gzip size and ETag, which do
 * not match the uncompressed byte ranges, and the first chunk failed with "Remote file changed".
 */
class ChunkDownloaderRemoteInfoTest {

    private var captured: Request? = null

    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            captured = chain.request()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Length", "58253258")
                .header("ETag", "\"16efb41\"")
                .header("Last-Modified", "Tue, 01 Dec 2026 10:00:00 GMT")
                .body(ByteArray(0).toResponseBody())
                .build()
        }
        .build()

    private val downloader = ChunkDownloader(mockk<DownloadDao>(relaxed = true), mockk<Context>(relaxed = true), client)

    @Test
    fun headRequestAsksForIdentityEncoding() = runBlocking {
        downloader.fetchRemoteInfo("https://example.com/file.zip")

        val request = captured!!
        assertEquals("HEAD", request.method)
        assertEquals("identity", request.header("Accept-Encoding"))
    }

    @Test
    fun headResponseFillsSizeAndValidators() = runBlocking {
        val info = downloader.fetchRemoteInfo("https://example.com/file.zip")

        assertEquals(58_253_258L, info.size)
        assertEquals("\"16efb41\"", info.etag)
        assertEquals("Tue, 01 Dec 2026 10:00:00 GMT", info.lastModified)
    }
}
