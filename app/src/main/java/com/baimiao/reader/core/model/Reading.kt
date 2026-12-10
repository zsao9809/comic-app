package com.baimiao.reader.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class ChapterReadState(
    val chapterId: String,
    val pageIndex: Int,
    val pageCount: Int,
    val completed: Boolean,
    val updatedAt: Long,
) {
    val progress: Float
        get() = if (pageCount <= 0) 0f else ((pageIndex + 1f) / pageCount).coerceIn(0f, 1f)
}

@Immutable
data class DownloadItem(
    val sourceId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String? = null,
    val coverUrl: String?,
    val pageCount: Int,
    val downloadedPages: Int,
    val bytes: Long,
    val state: DownloadStatus,
    val error: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val progress: Float
        get() = if (pageCount <= 0) 0f else (downloadedPages.toFloat() / pageCount).coerceIn(0f, 1f)
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    PAUSED,
}

@Immutable
data class DownloadGroup(
    val sourceId: String,
    val mangaId: String,
    val mangaTitle: String,
    val coverUrl: String?,
    val chapters: List<DownloadItem>,
) {
    val bytes: Long get() = chapters.sumOf { it.bytes }
    val completedCount: Int get() = chapters.count { it.state == DownloadStatus.COMPLETED }
    val activeCount: Int
        get() = chapters.count {
            it.state == DownloadStatus.QUEUED || it.state == DownloadStatus.DOWNLOADING
        }
}
