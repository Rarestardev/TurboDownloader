package com.rarestardev.turbodownloader.engine

import com.rarestardev.turbodownloader.engine.ResumeResponsePolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for how a chunk response is handled when resuming (added in 1.6.0). */
class ResumeResponsePolicyTest {

    private fun decide(
        code: Int,
        startByte: Long = 500,
        chunkStart: Long = 0,
        contentRangeStart: Long? = 500,
        stored: String? = "\"v1\"",
        response: String? = "\"v1\""
    ) = ResumeResponsePolicy.decide(code, startByte, chunkStart, contentRangeStart, stored, response)

    @Test
    fun `206 at the requested offset appends`() {
        assertEquals(Decision.Append, decide(206))
        assertEquals(Decision.Append, decide(206, contentRangeStart = null))
    }

    @Test
    fun `206 at another offset is retryable`() {
        assertTrue(decide(206, contentRangeStart = 0) is Decision.RetryableError)
    }

    @Test
    fun `200 for the first chunk restarts only that chunk`() {
        assertEquals(Decision.RestartChunk, decide(200, contentRangeStart = null))
    }

    @Test
    fun `200 for a later chunk fails clearly`() {
        assertTrue(decide(200, chunkStart = 1_000, startByte = 1_500, contentRangeStart = null) is Decision.RangeNotSupported)
    }

    @Test
    fun `200 with a different validator means the file changed`() {
        assertTrue(decide(200, contentRangeStart = null, response = "\"v2\"") is Decision.RemoteChanged)
    }

    @Test
    fun `416 means the file changed and 5xx is retryable and 404 is fatal`() {
        assertTrue(decide(416) is Decision.RemoteChanged)
        assertTrue(decide(503) is Decision.RetryableError)
        assertTrue(decide(404) is Decision.FatalError)
    }

    @Test
    fun `content range parsing`() {
        assertEquals(100L, ResumeResponsePolicy.parseContentRangeStart("bytes 100-199/1000"))
        assertNull(ResumeResponsePolicy.parseContentRangeStart(null))
        assertNull(ResumeResponsePolicy.parseContentRangeStart("garbage"))
    }

    @Test
    fun `if-range prefers a strong etag and never uses a weak one`() {
        assertEquals("\"abc\"", ResumeResponsePolicy.ifRangeValue("\"abc\"", "Mon, 01 Jan 2024 00:00:00 GMT"))
        assertEquals("Mon, 01 Jan 2024 00:00:00 GMT", ResumeResponsePolicy.ifRangeValue("W/\"abc\"", "Mon, 01 Jan 2024 00:00:00 GMT"))
        assertNull(ResumeResponsePolicy.ifRangeValue("W/\"abc\"", null))
    }
}
