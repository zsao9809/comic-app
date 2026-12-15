package com.baimiao.reader.ui.screens.downloads

import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStatusLineTest {
    private fun item(
        state: DownloadStatus,
        error: String? = null,
    ) = DownloadItem(
        sourceId = "source",
        mangaId = "manga",
        mangaTitle = "Manga",
        chapterId = "chapter",
        chapterTitle = "Chapter",
        coverUrl = null,
        pageCount = 10,
        downloadedPages = 0,
        bytes = 0,
        state = state,
        error = error,
        createdAt = 0,
        updatedAt = 0,
    )

    @Test
    fun `queued item explains offline wait when offline`() {
        val line = downloadStatusLine(item(DownloadStatus.QUEUED), isOnline = false, wifiOnly = true)

        assertTrue(line.contains("离线"))
    }

    @Test
    fun `queued item explains wifi-only wait when online`() {
        val line = downloadStatusLine(item(DownloadStatus.QUEUED), isOnline = true, wifiOnly = true)

        assertTrue(line.contains("Wi-Fi"))
    }

    @Test
    fun `queued item waits for any network when wifi only is disabled`() {
        val line = downloadStatusLine(item(DownloadStatus.QUEUED), isOnline = true, wifiOnly = false)

        assertTrue(line.contains("网络连接"))
    }

    @Test
    fun `failed item displays persisted storage reason`() {
        val reason = "存储空间不足，请清理约 12 MB 后重试"
        val line = downloadStatusLine(
            item(DownloadStatus.FAILED, error = reason),
            isOnline = true,
            wifiOnly = true,
        )

        assertEquals(reason, line)
    }

    @Test
    fun `failed item falls back to a retry hint when the persisted reason is blank`() {
        val line = downloadStatusLine(
            item(DownloadStatus.FAILED, error = "  "),
            isOnline = true,
            wifiOnly = true,
        )

        assertTrue(line.contains("重试"))
    }

    @Test
    fun `downloading item reports page progress`() {
        val line = downloadStatusLine(
            item(DownloadStatus.DOWNLOADING).copy(downloadedPages = 4, pageCount = 10),
            isOnline = true,
            wifiOnly = true,
        )

        assertEquals("正在下载 4/10 页", line)
    }
}
