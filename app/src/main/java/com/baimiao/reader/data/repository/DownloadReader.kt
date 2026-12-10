package com.baimiao.reader.data.repository

import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.DownloadItem

/**
 * Narrow read-only boundary the reader needs. It also keeps reader tests free of WorkManager and
 * filesystem setup while still exercising local-first behavior.
 */
interface DownloadReader {
    suspend fun localPages(sourceId: String, chapterId: String): List<ComicPage>

    suspend fun findDownload(sourceId: String, chapterId: String): DownloadItem?

    suspend fun downloadsForManga(sourceId: String, mangaId: String): List<DownloadItem>
}
