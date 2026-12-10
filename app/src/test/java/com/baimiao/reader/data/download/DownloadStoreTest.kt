package com.baimiao.reader.data.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.data.local.DownloadEntity
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadStoreTest {
    private lateinit var store: DownloadStore
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = DownloadStore(context)
        store.clearAll()
    }

    @After
    fun tearDown() {
        store.clearAll()
    }

    @Test
    fun `paths are sanitized and remain under the app download root`() {
        val directory = store.chapterDirectory("../source", "manga/../../x", "chapter id")
        val root = File(context.filesDir, "downloads").canonicalFile

        assertTrue(directory.canonicalPath.startsWith(root.canonicalPath))
        assertNotEquals("../source", directory.parentFile.name)
    }

    @Test
    fun `page file names cannot escape the chapter directory`() {
        val error = runCatching {
            store.pageFile("source", "manga", "chapter", "../../etc/passwd")
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `extension detection falls back from mime to extension`() {
        assertEquals("png", store.extensionFor("image/png", "x"))
        assertEquals("webp", store.extensionFor(null, "https://cdn/page.webp?token=1"))
        assertEquals("jpg", store.extensionFor(null, "https://cdn/page"))
        assertEquals("jpg", store.extensionFor("text/html", "https://cdn/page.jpg"))
    }

    @Test
    fun `local page files are only those that exist`() {
        val entity = DownloadEntity(
            sourceId = "source",
            chapterId = "chapter",
            mangaId = "manga",
            mangaTitle = "M",
            chapterTitle = "C",
            pageCount = 2,
            pageFiles = listOf("page_0001.jpg", "page_0002.jpg"),
            state = "COMPLETED",
            createdAt = 0,
            updatedAt = 0,
        )
        val directory = store.chapterDirectory("source", "manga", "chapter")
        directory.mkdirs()
        File(directory, "page_0001.jpg").writeBytes(ByteArray(10) { 1 })
        File(directory, "page_0002.jpg").writeText("")

        val files = store.localPageFiles(entity)

        assertEquals(1, files.size)
        assertEquals("page_0001.jpg", files.single().name)
    }

    @Test
    fun `clearing a chapter removes only its files`() {
        val directory = store.chapterDirectory("source", "manga", "chapter")
        directory.mkdirs()
        File(directory, "page_0001.jpg").writeBytes(ByteArray(4))

        store.clearChapter("source", "manga", "chapter")

        assertTrue(!directory.exists())
    }
}
