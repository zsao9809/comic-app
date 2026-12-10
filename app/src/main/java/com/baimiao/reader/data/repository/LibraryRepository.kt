package com.baimiao.reader.data.repository

import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.data.local.ChapterProgressDao
import com.baimiao.reader.data.local.LibraryDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class LibraryRepository(
    private val libraryDao: LibraryDao,
    private val progressDao: ChapterProgressDao,
    private val time: TimeProvider = TimeProvider.System,
) {
    fun observeLibrary(): Flow<List<LibraryItem>> = combine(
        libraryDao.observeAll(),
        progressDao.observeAll(),
    ) { library, progress ->
        val latestByManga = progress
            .groupBy { it.sourceId to it.mangaId }
            .mapValues { (_, rows) -> rows.maxByOrNull { it.updatedAt } }

        library.map { entity ->
            val row = latestByManga[entity.sourceId to entity.mangaId]
            LibraryItem(
                manga = entity.toManga(),
                addedAt = entity.addedAt,
                lastReadChapterId = row?.chapterId,
                lastReadChapterTitle = row?.chapterTitle,
                lastReadPage = row?.pageIndex ?: 0,
                lastPageCount = row?.pageCount ?: 0,
                updatedAt = maxOf(entity.updatedAt, row?.updatedAt ?: 0L),
            )
        }.sortedByDescending { it.updatedAt }
    }

    fun observeIsFollowed(sourceId: String, mangaId: String): Flow<Boolean> =
        libraryDao.observeOne(sourceId, mangaId).map { it != null }

    fun observeLibraryEntry(sourceId: String, mangaId: String): Flow<Manga?> =
        libraryDao.observeOne(sourceId, mangaId).map { it?.toManga() }

    fun observeCount(): Flow<Int> = libraryDao.observeCount()

    suspend fun isFollowed(sourceId: String, mangaId: String): Boolean =
        libraryDao.find(sourceId, mangaId) != null

    suspend fun add(manga: Manga) {
        val now = time.nowMillis()
        val existing = libraryDao.find(manga.sourceId, manga.id)
        libraryDao.upsert(
            manga.toLibraryEntity(now).copy(
                addedAt = existing?.addedAt ?: now,
                updatedAt = now,
            ),
        )
    }

    suspend fun remove(sourceId: String, mangaId: String) {
        libraryDao.delete(sourceId, mangaId)
    }

    /**
     * Removes or adds a title. Returns true when the title is now in the library.
     */
    suspend fun toggle(manga: Manga): Boolean {
        return if (isFollowed(manga.sourceId, manga.id)) {
            remove(manga.sourceId, manga.id)
            false
        } else {
            add(manga)
            true
        }
    }

    suspend fun updateMetadata(manga: Manga) {
        val existing = libraryDao.find(manga.sourceId, manga.id) ?: return
        libraryDao.upsert(
            manga.toLibraryEntity(existing.addedAt).copy(
                addedAt = existing.addedAt,
                updatedAt = existing.updatedAt,
            ),
        )
    }

    suspend fun entriesForRefresh(): List<Manga> = libraryDao.all().map { it.toManga() }
}
