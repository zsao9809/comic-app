package com.baimiao.reader.data.sync

import androidx.room.withTransaction
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.local.ChapterProgressEntity
import com.baimiao.reader.data.local.HistoryEntity
import com.baimiao.reader.data.local.LibraryEntity

/** Local three-table store used by [SyncManager]; implemented on Room by [SyncRepository]. */
interface SyncLocalStore {
    suspend fun exportPackage(nowMillis: Long): SyncPackage
    suspend fun mergePackage(pkg: SyncPackage): MergeOutcome
    suspend fun overwritePackage(pkg: SyncPackage): SyncCounts
    suspend fun clearLocalSyncData()
}

/**
 * Room-backed sync repository over exactly `library`, `history` and `chapter_progress`.
 *
 * - [exportPackage] maps the three Android tables to the protocol shape and sets Android's
 *   unsupported desktop fields to the protocol defaults (`null` / `0` / `false` / `"unknown"`).
 * - [mergePackage] applies whole-record LWW in a single transaction: insert missing rows, replace
 *   only when the source `updatedAt` is strictly greater, keep local on ties/older.
 * - [overwritePackage] clears the three tables and imports the package (preserving keys and
 *   timestamps) in a single transaction; callers must create the recovery snapshot first.
 * - [clearLocalSyncData] clears only the three sync tables.
 */
class SyncRepository(
    private val database: BaimiaoDatabase,
    private val time: TimeProvider = TimeProvider.System,
) : SyncLocalStore {
    private val libraryDao get() = database.libraryDao()
    private val historyDao get() = database.historyDao()
    private val progressDao get() = database.chapterProgressDao()

    suspend fun exportPackage(): SyncPackage = exportPackage(time.nowMillis())

    override suspend fun exportPackage(nowMillis: Long): SyncPackage = database.withTransaction {
        val library = libraryDao.all()
        val history = historyDao.all()
        val progress = progressDao.all()
        SyncValidator.sorted(
            SyncPackage(
                source = SOURCE_ANDROID,
                exportedAt = nowMillis,
                bookshelf = library.map { it.toBookshelfRecord() },
                history = history.map { it.toHistoryRecord() },
                chapterProgress = progress.map { it.toChapterProgressRecord() },
            ),
        )
    }

    override suspend fun mergePackage(pkg: SyncPackage): MergeOutcome {
        // Full structural validation before touching the database.
        SyncValidator.validateRecords(pkg)
        val source = SyncValidator.dedupe(pkg)
        return database.withTransaction {
            val library = LinkedHashMap<Pair<String, String>, LibraryEntity>()
            libraryDao.all().forEach { library[it.sourceId to it.mangaId] = it }
            val history = LinkedHashMap<Pair<String, String>, HistoryEntity>()
            historyDao.all().forEach { history[it.sourceId to it.mangaId] = it }
            val progress = LinkedHashMap<Pair<String, String>, ChapterProgressEntity>()
            progressDao.all().forEach { progress[it.sourceId to it.chapterId] = it }

            var inserted = 0
            var replaced = 0
            var skipped = 0

            for (record in source.bookshelf) {
                val key = record.comic.sourceId to record.comic.id
                val existing = library[key]
                when {
                    existing == null -> {
                        val entity = record.toEntity()
                        libraryDao.upsert(entity)
                        library[key] = entity
                        inserted++
                    }
                    record.updatedAt > existing.updatedAt -> {
                        val entity = record.toEntity()
                        libraryDao.upsert(entity)
                        library[key] = entity
                        replaced++
                    }
                    else -> skipped++
                }
            }

            for (record in source.history) {
                val key = record.sourceId to record.mangaId
                val existing = history[key]
                when {
                    existing == null -> {
                        val entity = record.toEntity()
                        historyDao.upsert(entity)
                        history[key] = entity
                        inserted++
                    }
                    record.updatedAt > existing.updatedAt -> {
                        val entity = record.toEntity()
                        historyDao.upsert(entity)
                        history[key] = entity
                        replaced++
                    }
                    else -> skipped++
                }
            }

            for (record in source.chapterProgress) {
                val key = record.sourceId to record.chapterId
                val existing = progress[key]
                when {
                    existing == null -> {
                        val entity = record.toEntity()
                        progressDao.upsert(entity)
                        progress[key] = entity
                        inserted++
                    }
                    record.updatedAt > existing.updatedAt -> {
                        val entity = record.toEntity()
                        progressDao.upsert(entity)
                        progress[key] = entity
                        replaced++
                    }
                    else -> skipped++
                }
            }

            MergeOutcome(
                sourceCounts = source.counts,
                localCounts = SyncCounts(library.size, history.size, progress.size),
                inserted = inserted,
                replaced = replaced,
                skipped = skipped,
            )
        }
    }

    override suspend fun overwritePackage(pkg: SyncPackage): SyncCounts {
        // Decode/validation happens before the recovery snapshot; validate again here so direct
        // callers cannot write a malformed package either.
        SyncValidator.validateRecords(pkg)
        val source = SyncValidator.dedupe(pkg)
        return database.withTransaction {
            libraryDao.clear()
            historyDao.clear()
            progressDao.clear()
            source.bookshelf.forEach { libraryDao.upsert(it.toEntity()) }
            source.history.forEach { historyDao.upsert(it.toEntity()) }
            source.chapterProgress.forEach { progressDao.upsert(it.toEntity()) }
            source.counts
        }
    }

    override suspend fun clearLocalSyncData() {
        database.withTransaction {
            libraryDao.clear()
            historyDao.clear()
            progressDao.clear()
        }
    }
}

private fun LibraryEntity.toBookshelfRecord(): BookshelfRecord = BookshelfRecord(
    comic = ComicRecord(
        sourceId = sourceId,
        id = mangaId,
        title = title,
        status = status,
        contentRating = contentRating,
        altTitle = altTitle,
        description = description,
        coverUrl = coverUrl,
        author = author,
        artist = artist,
        tags = tags,
        year = year,
        originalLanguage = originalLanguage,
        availableLanguages = availableLanguages,
        latestChapter = latestChapter,
        followedCount = null,
        updatedAt = null,
    ),
    addedAt = addedAt,
    updatedAt = updatedAt,
)

private fun BookshelfRecord.toEntity(): LibraryEntity = LibraryEntity(
    sourceId = comic.sourceId,
    mangaId = comic.id,
    title = comic.title,
    altTitle = comic.altTitle,
    description = comic.description,
    coverUrl = comic.coverUrl,
    author = comic.author,
    artist = comic.artist,
    status = comic.status,
    contentRating = comic.contentRating,
    tags = comic.tags,
    year = comic.year,
    originalLanguage = comic.originalLanguage,
    availableLanguages = comic.availableLanguages,
    latestChapter = comic.latestChapter,
    addedAt = addedAt,
    updatedAt = updatedAt,
)

private fun HistoryEntity.toHistoryRecord(): HistoryRecord = HistoryRecord(
    sourceId = sourceId,
    mangaId = mangaId,
    comicTitle = mangaTitle,
    chapterId = chapterId,
    chapterTitle = chapterTitle,
    pageIndex = pageIndex,
    pageCount = pageCount,
    updatedAt = updatedAt,
    comicAuthor = null,
    comicCoverUrl = coverUrl,
    comicDescription = null,
    comicStatus = "unknown",
    comicTags = emptyList(),
    chapterNumber = chapterNumber,
    chapterIndex = 0,
    verticalOffset = 0,
)

private fun HistoryRecord.toEntity(): HistoryEntity = HistoryEntity(
    sourceId = sourceId,
    mangaId = mangaId,
    mangaTitle = comicTitle,
    coverUrl = comicCoverUrl,
    chapterId = chapterId,
    chapterTitle = chapterTitle,
    chapterNumber = chapterNumber,
    pageIndex = pageIndex,
    pageCount = pageCount,
    updatedAt = updatedAt,
)

private fun ChapterProgressEntity.toChapterProgressRecord(): ChapterProgressRecord = ChapterProgressRecord(
    sourceId = sourceId,
    chapterId = chapterId,
    mangaId = mangaId,
    mangaTitle = mangaTitle,
    chapterTitle = chapterTitle,
    pageIndex = pageIndex,
    pageCount = pageCount,
    completed = completed,
    updatedAt = updatedAt,
    verticalOffset = 0,
    markedRead = false,
)

private fun ChapterProgressRecord.toEntity(): ChapterProgressEntity = ChapterProgressEntity(
    sourceId = sourceId,
    chapterId = chapterId,
    mangaId = mangaId,
    mangaTitle = mangaTitle,
    chapterTitle = chapterTitle,
    pageIndex = pageIndex,
    pageCount = pageCount,
    completed = completed,
    updatedAt = updatedAt,
)
