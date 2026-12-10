package com.baimiao.reader.data.repository

import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterReadState
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.data.local.ChapterProgressEntity
import com.baimiao.reader.data.local.DownloadEntity
import com.baimiao.reader.data.local.HistoryEntity
import com.baimiao.reader.data.local.LibraryEntity

internal fun Manga.toLibraryEntity(now: Long): LibraryEntity = LibraryEntity(
    sourceId = sourceId,
    mangaId = id,
    title = title,
    altTitle = altTitle,
    description = description,
    coverUrl = coverUrl,
    author = author,
    artist = artist,
    status = status.wireValue,
    contentRating = contentRating.wireValue,
    tags = tags,
    year = year,
    originalLanguage = originalLanguage,
    availableLanguages = availableLanguages,
    latestChapter = latestChapter,
    addedAt = now,
    updatedAt = now,
)

internal fun LibraryEntity.toManga(): Manga = Manga(
    sourceId = sourceId,
    id = mangaId,
    title = title,
    altTitle = altTitle,
    description = description,
    coverUrl = coverUrl,
    author = author,
    artist = artist,
    status = PublicationStatus.fromWire(status),
    contentRating = ContentRating.fromWire(contentRating),
    tags = tags,
    year = year,
    originalLanguage = originalLanguage,
    availableLanguages = availableLanguages,
    latestChapter = latestChapter,
    updatedAt = updatedAt,
)

internal fun ChapterProgressEntity.toReadState(): ChapterReadState = ChapterReadState(
    chapterId = chapterId,
    pageIndex = pageIndex,
    pageCount = pageCount,
    completed = completed,
    updatedAt = updatedAt,
)

internal fun HistoryEntity.toHistoryItem(): HistoryItem = HistoryItem(
    manga = Manga(
        sourceId = sourceId,
        id = mangaId,
        title = mangaTitle,
        coverUrl = coverUrl,
    ),
    chapter = Chapter(
        sourceId = sourceId,
        id = chapterId,
        mangaId = mangaId,
        title = chapterTitle,
        number = chapterNumber,
        pageCount = pageCount,
        language = "zh",
    ),
    pageIndex = pageIndex,
    pageCount = pageCount,
    updatedAt = updatedAt,
)

internal fun HistoryEntity.toChapter(): Chapter = Chapter(
    sourceId = sourceId,
    id = chapterId,
    mangaId = mangaId,
    title = chapterTitle,
    number = chapterNumber,
    pageCount = pageCount,
    language = "zh",
)

internal fun DownloadEntity.toItem(): DownloadItem = DownloadItem(
    sourceId = sourceId,
    mangaId = mangaId,
    mangaTitle = mangaTitle,
    chapterId = chapterId,
    chapterTitle = chapterTitle,
    chapterNumber = chapterNumber,
    coverUrl = coverUrl,
    pageCount = pageCount,
    downloadedPages = downloadedPages,
    bytes = bytes,
    state = runCatching { DownloadStatus.valueOf(state) }.getOrDefault(DownloadStatus.FAILED),
    error = error,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
