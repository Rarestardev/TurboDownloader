package com.rarestardev.turbodownloader.utils

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rarestardev.turbodownloader.storage.ChunkEntity
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Android 10+ (MediaStore): the merged file lands in `Download/<subfolder>/` and in the
 * `Download` root without one. Every file written here is deleted again.
 */
@RunWith(AndroidJUnit4::class)
class MergeChunksHelperSubfolderTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var tempDir: File
    private val created = mutableListOf<Uri>()
    private val stamp = System.currentTimeMillis()

    @Before
    fun setUp() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        tempDir = File(context.cacheDir, "merge-subfolder-test").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        created.forEach { context.contentResolver.delete(it, null, null) }
        if (::tempDir.isInitialized) tempDir.deleteRecursively()
    }

    private fun writeParts(): Pair<List<ChunkEntity>, ByteArray> {
        val a = "first-part-".toByteArray()
        val b = "second-part".toByteArray()
        DownloadTempFiles.chunkFile(tempDir, 0).writeBytes(a)
        DownloadTempFiles.chunkFile(tempDir, 1).writeBytes(b)
        val chunks = listOf(
            ChunkEntity("t", 1, a.size.toLong(), (a.size + b.size - 1).toLong(), b.size.toLong(), true),
            ChunkEntity("t", 0, 0, (a.size - 1).toLong(), a.size.toLong(), true)
        )
        return chunks to (a + b)
    }

    private fun relativePathOf(uri: Uri): String? =
        context.contentResolver.query(
            uri, arrayOf(MediaStore.Downloads.RELATIVE_PATH), null, null, null
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun merge(name: String, subfolder: String?): Uri {
        val (chunks, expected) = writeParts()
        val uri = MergeChunksHelper.mergeChunkToDownloads(
            context, chunks, tempDir, name, "application/octet-stream", subfolder
        )
        assertNotNull(uri)
        created += uri!!
        val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assertArrayEquals(expected, bytes)
        return uri
    }

    @Test
    fun persianSubfolder_landsInDownloadSubfolder() {
        val uri = merge("silo-$stamp.bin", "روناک فیلم/Silo-test-$stamp")
        assertEquals("Download/روناک فیلم/Silo-test-$stamp/", relativePathOf(uri))
    }

    @Test
    fun messySubfolder_isCleanedBeforeSaving() {
        val uri = merge("clean-$stamp.bin", "  روناک فیلم \\ Silo-test-$stamp // a:b ")
        assertEquals("Download/روناک فیلم/Silo-test-$stamp/a_b/", relativePathOf(uri))
    }

    @Test
    fun noSubfolder_landsInDownloadRoot_asBefore() {
        val uri = merge("root-$stamp.bin", null)
        assertEquals("Download/", relativePathOf(uri))
        val legacy = MergeChunksHelper.mergeChunkToDownloads(
            context, writeParts().first, tempDir, "root5-$stamp.bin", "application/octet-stream"
        )
        assertNotNull(legacy)
        created += legacy!!
        assertEquals("Download/", relativePathOf(legacy))
    }

    @Test
    fun rejectedSubfolder_fallsBackToDownloadRoot() {
        val uri = merge("reject-$stamp.bin", "../outside")
        assertEquals("Download/", relativePathOf(uri))
    }
}
