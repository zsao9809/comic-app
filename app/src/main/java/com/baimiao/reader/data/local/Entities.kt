package com.baimiao.reader.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "library",
    primaryKeys = ["sourceId", "mangaId"],
    indices = [Index("updatedAt")],
)
data class LibraryEntity(
    val sourceId: String,
    val mangaId: String,
    val title: String,
    val altTitle: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String,
    val contentRating: String,
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val originalLanguage: String? = null,
    val availableLanguages: List<String> = emptyList(),
    val latestChapter: String? = null,
    val addedAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "history",
    primaryKeys = ["sourceId", "mangaId"],
    indices = [Index("updatedAt")],
)
data class HistoryEntity(
    val sourceId: String,
    val mangaId: String,
    val mangaTitle: String,
    val coverUrl: String? = null,
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String? = null,
    val pageIndex: Int,
    val pageCount: Int,
    val updatedAt: Long,
)

@Entity(
    tableName = "chapter_progress",
    primaryKeys = ["sourceId", "chapterId"],
    indices = [Index("updatedAt"), Index(value = ["sourceId", "mangaId"])],
)
data class ChapterProgressEntity(
    val sourceId: String,
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterTitle: String,
    val pageIndex: Int,
    val pageCount: Int,
    val completed: Boolean,
    val updatedAt: Long,
)

@Entity(
    tableName = "downloads",
    primaryKeys = ["sourceId", "chapterId"],
    indices = [Index("updatedAt"), Index(value = ["sourceId", "mangaId"])],
)
data class DownloadEntity(
    val sourceId: String,
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterTitle: String,
    val chapterNumber: String? = null,
    val coverUrl: String? = null,
    val pageCount: Int,
    val downloadedPages: Int = 0,
    val bytes: Long = 0,
    val pageFiles: List<String> = emptyList(),
    val state: String = DownloadState.QUEUED.name,
    val error: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

enum class DownloadState {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    PAUSED,
}

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val lastUsedAt: Long,
)
