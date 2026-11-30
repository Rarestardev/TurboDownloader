package com.rarestardev.turbodownloader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteInfoPolicyTest {

    @Test
    fun unknownInfoHasNoSizeAndNoValidators() {
        assertEquals(-1L, RemoteInfoPolicy.UNKNOWN.size)
        assertNull(RemoteInfoPolicy.UNKNOWN.etag)
        assertNull(RemoteInfoPolicy.UNKNOWN.lastModified)
    }

    @Test
    fun lookupOnlyWhenSizeUnknownAndNoChunksYet() {
        assertTrue(RemoteInfoPolicy.needsLookup(totalBytes = -1, hasChunks = false))
        assertTrue(RemoteInfoPolicy.needsLookup(totalBytes = 0, hasChunks = false))
        assertFalse(RemoteInfoPolicy.needsLookup(totalBytes = -1, hasChunks = true))
        assertFalse(RemoteInfoPolicy.needsLookup(totalBytes = 1024, hasChunks = false))
        assertFalse(RemoteInfoPolicy.needsLookup(totalBytes = 1024, hasChunks = true))
    }

    @Test
    fun chunkCountIsClampedToSize() {
        assertEquals(8, RemoteInfoPolicy.chunkCountFor(requested = 8, sizeBytes = 10_000_000))
        assertEquals(3, RemoteInfoPolicy.chunkCountFor(requested = 8, sizeBytes = 3))
        assertEquals(1, RemoteInfoPolicy.chunkCountFor(requested = 0, sizeBytes = 100))
        assertEquals(4, RemoteInfoPolicy.chunkCountFor(requested = 4, sizeBytes = -1))
        assertEquals(1, RemoteInfoPolicy.chunkCountFor(requested = -2, sizeBytes = -1))
    }
}
