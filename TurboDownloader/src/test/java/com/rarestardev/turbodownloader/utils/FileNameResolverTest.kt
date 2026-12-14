package com.rarestardev.turbodownloader.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameResolverTest {

    /** Stands in for MimeTypeMap, which does not work in JVM unit tests. */
    private val mimes = mapOf(
        "video/mp4" to "mp4",
        "image/jpeg" to "jpg",
        "text/html" to "html",
        "application/pdf" to "pdf",
        "application/octet-stream" to "bin"
    )
    private val lookup: (String) -> String? = { mimes[it] }

    private val persian = "\u0641\u06CC\u0644\u0645" // "film"

    private fun name(
        url: String,
        finalUrl: String? = null,
        disposition: String? = null,
        type: String? = null
    ) = FileNameResolver.resolve(url, finalUrl, disposition, type, nowMillis = 1234L, extensionForMime = lookup)

    // ---- URL

    @Test
    fun plainUrlUsesLastPathSegment() {
        assertEquals("movie.mp4", name("https://example.com/files/movie.mp4"))
    }

    @Test
    fun queryAndFragmentAreStripped() {
        assertEquals("movie.mp4", name("https://example.com/a/movie.mp4?token=abc.def&x=/y#part"))
        assertEquals("movie.mp4", name("https://example.com/a/movie.mp4#t=10"))
    }

    @Test
    fun percentEncodedPersianNameIsDecoded() {
        assertEquals("$persian.mp4", name("https://example.com/dl/%D9%81%DB%8C%D9%84%D9%85.mp4"))
    }

    @Test
    fun spacesAndPlusInPathAreDecodedCorrectly() {
        assertEquals("my file.zip", name("https://example.com/my%20file.zip"))
        assertEquals("a+b.zip", name("https://example.com/a+b.zip"))
    }

    @Test
    fun invalidUtf8EscapeIsKeptAsWritten() {
        assertEquals("100%.txt", name("https://example.com/100%.txt"))
        assertEquals("a%ZZb.txt", name("https://example.com/a%ZZb.txt"))
    }

    @Test
    fun trailingSlashUsesLastNonEmptySegment() {
        assertEquals("pack.zip", name("https://example.com/pack.zip/"))
    }

    @Test
    fun hostOnlyAndEmptyPathFallBackToTimestamp() {
        assertEquals("file_1234", name("https://example.com"))
        assertEquals("file_1234", name("https://example.com/"))
        assertEquals("file_1234", name("https://example.com/?id=3"))
        assertEquals("file_1234", name(""))
    }

    @Test
    fun emptyPathStillGetsExtensionFromContentType() {
        assertEquals("file_1234.pdf", name("https://example.com/", type = "application/pdf"))
    }

    @Test
    fun redirectTargetWinsWhenOriginalHasNoExtension() {
        assertEquals(
            "release.zip",
            name("https://example.com/download?id=7", finalUrl = "https://cdn.example.com/x/release.zip?sig=1")
        )
        assertEquals(
            "original.zip",
            name("https://example.com/original.zip", finalUrl = "https://cdn.example.com/other.bin")
        )
    }

    // ---- Content-Disposition

    @Test
    fun contentDispositionQuotedFilename() {
        assertEquals(
            "report 2026.pdf",
            name("https://example.com/get?id=1", disposition = "attachment; filename=\"report 2026.pdf\"")
        )
    }

    @Test
    fun contentDispositionTokenFilenameAndOtherParameters() {
        assertEquals(
            "a.zip",
            name("https://example.com/x", disposition = "attachment; size=10; filename=a.zip; creation-date=\"x\"")
        )
    }

    @Test
    fun contentDispositionWinsOverUrl() {
        assertEquals(
            "real.mkv",
            name("https://example.com/other.mp4", disposition = "attachment; filename=\"real.mkv\"")
        )
    }

    @Test
    fun contentDispositionExtendedValueIsUtf8PercentDecoded() {
        assertEquals(
            "$persian.mp4",
            name(
                "https://example.com/x",
                disposition = "attachment; filename*=UTF-8''%D9%81%DB%8C%D9%84%D9%85.mp4"
            )
        )
    }

    @Test
    fun extendedValueBeatsPlainFilenameInEitherOrder() {
        val ext = "filename*=UTF-8''%D9%81%DB%8C%D9%84%D9%85.mp4"
        val plain = "filename=\"fallback.mp4\""
        assertEquals("$persian.mp4", name("https://e.com/x", disposition = "attachment; $plain; $ext"))
        assertEquals("$persian.mp4", name("https://e.com/x", disposition = "attachment; $ext; $plain"))
    }

    @Test
    fun extendedValueWithLanguageAndIsoCharset() {
        assertEquals(
            "caf\u00E9.txt",
            FileNameResolver.fromContentDisposition("attachment; filename*=ISO-8859-1'en'caf%E9.txt")
        )
    }

    @Test
    fun malformedExtendedValueFallsBackToPlainFilename() {
        assertEquals(
            "plain.bin",
            FileNameResolver.fromContentDisposition("attachment; filename*=bogus; filename=\"plain.bin\"")
        )
        assertEquals(
            "plain.bin",
            FileNameResolver.fromContentDisposition("attachment; filename*=NOPE-9''x.txt; filename=plain.bin")
        )
    }

    @Test
    fun quotedFilenameWithEscapedQuoteAndSemicolon() {
        assertEquals(
            "a;b_c.txt",
            FileNameResolver.fromContentDisposition("attachment; filename=\"a;b\\\"c.txt\"")
        )
    }

    @Test
    fun dispositionWithoutFilenameFallsBackToUrl() {
        assertEquals("pic.jpg", name("https://example.com/pic.jpg", disposition = "inline"))
        assertNull(FileNameResolver.fromContentDisposition("attachment"))
        assertNull(FileNameResolver.fromContentDisposition(null))
        assertNull(FileNameResolver.fromContentDisposition("  "))
    }

    @Test
    fun percentEncodedPlainFilenameIsDecodedOnlyWhenValid() {
        assertEquals("a b.txt", FileNameResolver.fromContentDisposition("attachment; filename=\"a%20b.txt\""))
        assertEquals("50%off.txt", FileNameResolver.fromContentDisposition("attachment; filename=\"50%off.txt\""))
    }

    @Test
    fun directoryPartOfServerNameIsDropped() {
        assertEquals("passwd", FileNameResolver.fromContentDisposition("attachment; filename=\"../../etc/passwd\""))
        assertEquals("evil.exe", FileNameResolver.fromContentDisposition("attachment; filename=\"C:\\\\Windows\\\\evil.exe\""))
    }

    // ---- Content-Type

    @Test
    fun extensionAddedFromContentTypeWhenNameHasNone() {
        assertEquals("download.mp4", name("https://example.com/download", type = "video/mp4"))
        assertEquals("photo.jpg", name("https://example.com/photo", type = "image/jpeg; charset=binary"))
        assertEquals("photo.jpg", name("https://example.com/photo", type = " IMAGE/JPEG "))
    }

    @Test
    fun extensionAlsoAddedToContentDispositionName() {
        assertEquals("report.pdf", name("https://e.com/x", disposition = "attachment; filename=report", type = "application/pdf"))
    }

    @Test
    fun existingExtensionIsNeverReplaced() {
        assertEquals("clip.mkv", name("https://example.com/clip.mkv", type = "video/mp4"))
    }

    @Test
    fun genericOrUnknownContentTypeAddsNothing() {
        assertEquals("blob", name("https://example.com/blob", type = "application/octet-stream"))
        assertEquals("blob", name("https://example.com/blob", type = "application/x-unknown-thing"))
        assertEquals("blob", name("https://example.com/blob", type = "garbage"))
        assertEquals("blob", name("https://example.com/blob", type = null))
    }

    @Test
    fun leadingDotNameAndTrailingDotCountAsNoExtension() {
        assertEquals("archive.pdf", name("https://example.com/archive.", type = "application/pdf"))
    }

    // ---- sanitizing

    @Test
    fun everyIllegalCharacterBecomesUnderscore() {
        assertEquals("a_b_c_d_e_f_g_h.txt", FileNameResolver.clean("a:b*c?d\"e<f>g|h.txt"))
        assertEquals("a_b.txt", FileNameResolver.clean("a\u0000b.txt"))
        assertEquals("a_b_c.txt", FileNameResolver.clean("a\tb\nc.txt"))
    }

    @Test
    fun encodedSlashInUrlSegmentCannotEscapeTheFolder() {
        assertEquals("passwd", name("https://example.com/..%2F..%2Fetc%2Fpasswd"))
        assertEquals("evil.txt", name("https://example.com/x/..%5C..%5Cevil.txt"))
    }

    @Test
    fun dotNamesAndOnlyIllegalNamesAreRejected() {
        assertNull(FileNameResolver.clean(".."))
        assertNull(FileNameResolver.clean("."))
        assertNull(FileNameResolver.clean("???"))
        assertNull(FileNameResolver.clean("   "))
        assertEquals("file_1234", name("https://example.com/..", disposition = "attachment; filename=\"???\""))
    }

    @Test
    fun surroundingSpacesAndDotsAreTrimmed() {
        assertEquals("a.txt", FileNameResolver.clean("  a.txt. "))
    }

    @Test
    fun longNamesAreCutButKeepTheExtension() {
        val long = "x".repeat(500) + ".mp4"
        val result = name("https://example.com/$long")
        assertEquals(FileNameResolver.MAX_NAME_LENGTH, result.length)
        assertTrue(result.endsWith(".mp4"))
    }

    @Test
    fun longNameWithoutExtensionGetsContentTypeExtensionWithinLimit() {
        val result = name("https://example.com/" + "y".repeat(400), type = "video/mp4")
        assertEquals(FileNameResolver.MAX_NAME_LENGTH, result.length)
        assertTrue(result.endsWith(".mp4"))
    }

    @Test
    fun longNameIsNotCutInsideASurrogatePair() {
        val emoji = "\uD83D\uDE00"
        val result = name("https://example.com/a" + emoji.repeat(150) + ".txt")
        assertTrue(result.length <= FileNameResolver.MAX_NAME_LENGTH)
        assertTrue(result.endsWith(".txt"))
        // A lone surrogate would not survive a UTF-8 round trip.
        assertEquals(result, String(result.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
    }

    @Test
    fun resultIsNeverEmpty() {
        listOf("", "   ", "?", "#", "http://", "://", "/", "////").forEach {
            assertTrue(it, name(it).isNotEmpty())
        }
    }
}
