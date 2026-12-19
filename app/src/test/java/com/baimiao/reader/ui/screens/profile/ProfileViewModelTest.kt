package com.baimiao.reader.ui.screens.profile

import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakeComicSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileViewModelTest {
    private fun item(
        chapterId: String,
        state: DownloadStatus,
        bytes: Long = 0L,
    ) = DownloadItem(
        sourceId = "source",
        mangaId = "manga",
        mangaTitle = "Manga",
        chapterId = chapterId,
        chapterTitle = "Chapter $chapterId",
        coverUrl = null,
        pageCount = 10,
        downloadedPages = if (state == DownloadStatus.COMPLETED) 10 else 0,
        bytes = bytes,
        state = state,
        error = null,
        createdAt = 0L,
        updatedAt = 0L,
    )

    @Test
    fun `download summary tracks active paused failed and completed chapters`() {
        val summary = summarizeDownloads(
            listOf(
                item("queued", DownloadStatus.QUEUED),
                item("downloading", DownloadStatus.DOWNLOADING),
                item("paused", DownloadStatus.PAUSED),
                item("failed", DownloadStatus.FAILED),
                item("done", DownloadStatus.COMPLETED, bytes = 2048L),
            ),
        )

        assertEquals(1, summary.completed)
        assertEquals(2, summary.active)
        assertEquals(1, summary.paused)
        assertEquals(1, summary.failed)
        assertEquals(2048L, summary.completedBytes)
    }

    @Test
    fun `download summary text surfaces non-completed states`() {
        val text = formatDownloadSummary(
            DownloadSummary(
                completed = 2,
                active = 1,
                paused = 1,
                failed = 3,
                completedBytes = 1024L * 1024L,
            ),
        ).orEmpty()

        assertTrue(text.contains("2 话"))
        assertTrue(text.contains("1 个进行中"))
        assertTrue(text.contains("1 个已暂停"))
        assertTrue(text.contains("3 个失败"))
    }

    @Test
    fun `empty download summary is omitted`() {
        assertNull(formatDownloadSummary(DownloadSummary()))
    }

    @Test
    fun `source display name resolves the active source from the registry`() {
        val registry = SourceRegistry(
            listOf(
                TestSource("dongman", "咚漫"),
                TestSource("mangadex", "MangaDex"),
            ),
        )

        assertEquals("咚漫", sourceDisplayName(registry, "dongman"))
        assertEquals("MangaDex", sourceDisplayName(registry, "mangadex"))
        assertEquals("内容源", sourceDisplayName(registry, "missing"))
    }

    private class TestSource(
        override val id: String,
        override val name: String,
    ) : ComicSource by FakeComicSource()
}
