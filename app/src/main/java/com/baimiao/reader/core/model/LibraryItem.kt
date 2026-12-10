package com.baimiao.reader.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class LibraryItem(
    val manga: Manga,
    val addedAt: Long,
    val lastReadChapterId: String? = null,
    val lastReadChapterTitle: String? = null,
    val lastReadPage: Int = 0,
    val lastPageCount: Int = 0,
    val updatedAt: Long = addedAt,
) {
    val progress: Float
        get() = if (lastPageCount <= 0) 0f else (lastReadPage + 1f) / lastPageCount
}

@Immutable
data class HistoryItem(
    val manga: Manga,
    val chapter: Chapter,
    val pageIndex: Int,
    val pageCount: Int,
    val updatedAt: Long,
) {
    val progress: Float
        get() = if (pageCount <= 0) 0f else (pageIndex + 1f) / pageCount
}
