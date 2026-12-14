package com.rarestardev.turbodownloader.java

import android.content.Context
import android.util.Log
import com.rarestardev.turbodownloader.model.BatchDownloadResult
import com.rarestardev.turbodownloader.model.BatchItemResult
import com.rarestardev.turbodownloader.model.DownloadProgress
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.state.DownloadState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic

/** Kotlin-only helpers for the Java API tests: mocks and values Java cannot create itself. */
object JavaTestSupport {
    /** A relaxed mock Context whose applicationContext is itself; android.util.Log is stubbed. */
    @JvmStatic
    fun relaxedContext(): Context {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        return context
    }

    /** A running state for [id]; Java cannot build one because DownloadId is a value class. */
    @JvmStatic
    fun running(id: String): DownloadState =
        DownloadState.Running(DownloadId(id), DownloadProgress(100, 10, 5, 2))

    /** A batch result with one accepted and one rejected link. */
    @JvmStatic
    fun batchResult(): BatchDownloadResult = BatchDownloadResult(
        listOf(
            BatchItemResult.Accepted(0, "https://a.example/x.zip", DownloadId("id-0"), "x.zip"),
            BatchItemResult.Rejected(1, "", com.rarestardev.turbodownloader.model.BatchRejectReason.BLANK_URL)
        )
    )
}
