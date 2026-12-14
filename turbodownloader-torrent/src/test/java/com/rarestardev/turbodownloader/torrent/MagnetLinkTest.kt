package com.rarestardev.turbodownloader.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetLinkTest {

    @Test
    fun parsesHexInfoHashNameAndTrackers() {
        val link = MagnetLink.parse(
            "magnet:?xt=urn:btih:DD8255ECDC7CA55FB0BBF81323D87062DB1F6D1C&dn=Big+Buck+Bunny" +
                "&tr=udp%3A%2F%2Fexplodie.org%3A6969&tr=wss%3A%2F%2Ftracker.openwebtorrent.com"
        )!!
        assertEquals("dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c", link.infoHash)
        assertEquals("Big Buck Bunny", link.displayName)
        assertEquals(listOf("udp://explodie.org:6969", "wss://tracker.openwebtorrent.com"), link.trackers)
    }

    @Test
    fun convertsBase32InfoHashToHex() {
        // Base32 of the 20 bytes 0x00..0x13.
        val link = MagnetLink.parse("magnet:?xt=urn:btih:AAAQEAYEAUDAOCAJBIFQYDIOB4IBCEQT")!!
        assertEquals("000102030405060708090a0b0c0d0e0f10111213", link.infoHash)
    }

    @Test
    fun acceptsV2OnlyLinks() {
        val sha256 = "a".repeat(64)
        val link = MagnetLink.parse("magnet:?xt=urn:btmh:1220$sha256")!!
        assertEquals("a".repeat(40), link.infoHash)
    }

    @Test
    fun prefersV1HashOfHybridLinks() {
        val link = MagnetLink.parse(
            "magnet:?xt=urn:btmh:1220" + "b".repeat(64) + "&xt=urn:btih:" + "c".repeat(40)
        )!!
        assertEquals("c".repeat(40), link.infoHash)
    }

    @Test
    fun rejectsInvalidLinks() {
        assertNull(MagnetLink.parse("https://example.com/file.torrent"))
        assertNull(MagnetLink.parse("magnet:?dn=no-hash"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:1234"))
        assertNull(MagnetLink.parse("magnet:?xt=urn:sha1:" + "a".repeat(40)))
        assertFalse(MagnetLink.isValid(""))
        assertTrue(MagnetLink.isValid("  MAGNET:?xt=urn:btih:" + "A".repeat(40) + "  "))
    }
}
