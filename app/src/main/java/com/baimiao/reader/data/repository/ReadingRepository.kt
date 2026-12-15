package com.baimiao.reader.data.repository

import androidx.room.withTransaction
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterReadState
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.ReadingStats
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.local.ChapterProgressEntity
import com.baimiao.reader.data.local.HistoryEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class ReadingRepository(
    private val database: BaimiaoDatabase,
    private val time: TimeProvider = TimeProvider.System,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    private val historyDao = database.historyDao()
    private val progressDao = database.chapterProgressDao()
    private val libraryDao = database.libraryDao()

    fun observeHistory(limit: Int = 30): Flow<List<HistoryItem>> =
        historyDao.observeRecent(limit).map { rows -> rows.map { it.toHistoryItem() } }

    fun observeHistoryForManga(sourceId: String, mangaId: String): Flow<HistoryItem?> =
        historyDao.observeOne(sourceId, mangaId).map { it?.toHistoryItem() }

    fun observeChapterStates(sourceId: String, mangaId: String): Flow<List<ChapterReadState>> =
        progressDao.observeForManga(sourceId, mangaId).map { rows -> rows.map { it.toReadState() } }

    /**
     * Returns the page to reopen a chapter at. Already-completed chapters restart from the first
     * page so re-reading starts at the beginning instead of the last page.
     */
    suspend fun resumePage(sourceId: String, chapterId: String): Int {
        val progress = progressDao.find(sourceId, chapterId) ?: return 0
        return if (progress.completed) 0 else progress.pageIndex.coerceAtLeast(0)
    }

    /**
     * Persists page progress and refreshes the per-title history row atomically. A chapter that
     * already reached completed stays completed when the reader goes back to re-read a page.
     */
    suspend fun saveProgress(
        manga: Manga,
        chapter: Chapter,
        pageIndex: Int,
        pageCount: Int,
    ) {
        if (chapter.id.isBlank() || pageCount <= 0) return
        val safePage = pageIndex.coerceIn(0, pageCount - 1)
        val now = time.nowMillis()
        database.withTransaction {
            val existing = progressDao.find(manga.sourceId, chapter.id)
            val completed = existing?.completed == true || safePage >= pageCount - 1
            val previousHistory = historyDao.find(manga.sourceId, manga.id)
            val historyPage = if (
                existing?.completed == true &&
                safePage == 0 &&
                previousHistory?.chapterId == chapter.id &&
                previousHistory.pageCount == pageCount
            ) {
                previousHistory.pageIndex.coerceIn(0, pageCount - 1)
            } else {
                safePage
            }
            progressDao.upsert(
                ChapterProgressEntity(
                    sourceId = manga.sourceId,
                    chapterId = chapter.id,
                    mangaId = manga.id,
                    mangaTitle = manga.title,
                    chapterTitle = chapter.title,
                    pageIndex = safePage,
                    pageCount = pageCount,
                    completed = completed,
                    updatedAt = now,
                ),
            )
            historyDao.upsert(
                HistoryEntity(
                    sourceId = manga.sourceId,
                    mangaId = manga.id,
                    mangaTitle = manga.title,
                    coverUrl = manga.coverUrl,
                    chapterId = chapter.id,
                    chapterTitle = chapter.title,
                    chapterNumber = chapter.number,
                    pageIndex = historyPage,
                    pageCount = pageCount,
                    updatedAt = now,
                ),
            )
        }
    }

    suspend fun markCompleted(manga: Manga, chapter: Chapter) {
        val now = time.nowMillis()
        database.withTransaction {
            val existing = progressDao.find(manga.sourceId, chapter.id)
            progressDao.upsert(
                ChapterProgressEntity(
                    sourceId = manga.sourceId,
                    chapterId = chapter.id,
                    mangaId = manga.id,
                    mangaTitle = manga.title,
                    chapterTitle = chapter.title,
                    pageIndex = (chapter.pageCount - 1).coerceAtLeast(existing?.pageIndex ?: 0),
                    pageCount = maxOf(chapter.pageCount, existing?.pageCount ?: 0),
                    completed = true,
                    updatedAt = now,
                ),
            )
        }
    }

    suspend fun markCompleted(manga: Manga, chapters: List<Chapter>) {
        if (chapters.isEmpty()) return
        val now = time.nowMillis()
        database.withTransaction {
            chapters.forEach { chapter ->
                val existing = progressDao.find(manga.sourceId, chapter.id)
                progressDao.upsert(
                    ChapterProgressEntity(
                        sourceId = manga.sourceId,
                        chapterId = chapter.id,
                        mangaId = manga.id,
                        mangaTitle = manga.title,
                        chapterTitle = chapter.title,
                        pageIndex = (chapter.pageCount - 1).coerceAtLeast(0),
                        pageCount = chapter.pageCount.coerceAtLeast(1),
                        completed = true,
                        updatedAt = now,
                    ),
                )
                if (existing == null) {
                    // no-op: bulk marking should not reorder history
                }
            }
        }
    }

    suspend fun clearHistory() {
        database.withTransaction {
            historyDao.clear()
            progressDao.clear()
        }
    }

    suspend fun removeHistoryForManga(sourceId: String, mangaId: String) {
        historyDao.delete(sourceId, mangaId)
    }

    /**
     * Removes the history row and all chapter progress for a single title so it disappears from
     * history and read markers without touching the library or other titles.
     */
    suspend fun clearHistoryAndProgressForManga(sourceId: String, mangaId: String) {
        database.withTransaction {
            historyDao.delete(sourceId, mangaId)
            progressDao.deleteForManga(sourceId, mangaId)
        }
    }

    fun observeStats(): Flow<ReadingStats> {
        val since = weekStartMillis()
        return combine(
            libraryDao.observeCount(),
            progressDao.observeCompletedCount(),
            progressDao.observeChaptersSince(since),
            progressDao.observeActiveDaysSince(since),
        ) { library, completed, weekChapters, activeDays ->
            ReadingStats(
                libraryCount = library,
                completedChapters = completed,
                chaptersThisWeek = weekChapters,
                activeDaysThisWeek = activeDays,
            )
        }
    }

    private fun weekStartMillis(): Long {
        val now = Instant.ofEpochMilli(time.nowMillis()).atZone(zoneId)
        val monday = now.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .toLocalDate()
            .atStartOfDay(zoneId)
        return monday.toInstant().toEpochMilli()
    }
}
