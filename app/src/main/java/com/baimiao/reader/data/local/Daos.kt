package com.baimiao.reader.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<LibraryEntity>>

    @Query("SELECT * FROM library WHERE sourceId = :sourceId AND mangaId = :mangaId LIMIT 1")
    fun observeOne(sourceId: String, mangaId: String): Flow<LibraryEntity?>

    @Query("SELECT * FROM library WHERE sourceId = :sourceId AND mangaId = :mangaId LIMIT 1")
    suspend fun find(sourceId: String, mangaId: String): LibraryEntity?

    @Query("SELECT * FROM library ORDER BY updatedAt DESC")
    suspend fun all(): List<LibraryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LibraryEntity)

    @Query("DELETE FROM library WHERE sourceId = :sourceId AND mangaId = :mangaId")
    suspend fun delete(sourceId: String, mangaId: String)

    @Query("DELETE FROM library")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM library")
    fun observeCount(): Flow<Int>
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE sourceId = :sourceId AND mangaId = :mangaId LIMIT 1")
    suspend fun find(sourceId: String, mangaId: String): HistoryEntity?

    @Query("SELECT * FROM history WHERE sourceId = :sourceId AND mangaId = :mangaId LIMIT 1")
    fun observeOne(sourceId: String, mangaId: String): Flow<HistoryEntity?>

    @Query("SELECT * FROM history ORDER BY updatedAt DESC")
    suspend fun all(): List<HistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HistoryEntity)

    @Query("DELETE FROM history WHERE sourceId = :sourceId AND mangaId = :mangaId")
    suspend fun delete(sourceId: String, mangaId: String)

    @Query("DELETE FROM history")
    suspend fun clear()
}

@Dao
interface ChapterProgressDao {
    @Query("SELECT * FROM chapter_progress WHERE sourceId = :sourceId AND chapterId = :chapterId LIMIT 1")
    suspend fun find(sourceId: String, chapterId: String): ChapterProgressEntity?

    @Query("SELECT * FROM chapter_progress WHERE sourceId = :sourceId AND mangaId = :mangaId ORDER BY updatedAt DESC")
    fun observeForManga(sourceId: String, mangaId: String): Flow<List<ChapterProgressEntity>>

    @Query("SELECT * FROM chapter_progress ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ChapterProgressEntity>>

    @Query("SELECT * FROM chapter_progress ORDER BY updatedAt DESC")
    suspend fun all(): List<ChapterProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChapterProgressEntity)

    @Query("UPDATE chapter_progress SET completed = 1 WHERE sourceId = :sourceId AND chapterId = :chapterId")
    suspend fun markCompleted(sourceId: String, chapterId: String)

    @Query("DELETE FROM chapter_progress WHERE sourceId = :sourceId AND mangaId = :mangaId")
    suspend fun deleteForManga(sourceId: String, mangaId: String)

    @Query("DELETE FROM chapter_progress")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM chapter_progress WHERE completed = 1")
    fun observeCompletedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM chapter_progress WHERE updatedAt >= :since")
    fun observeChaptersSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(DISTINCT date(updatedAt / 1000, 'unixepoch', 'localtime')) FROM chapter_progress WHERE updatedAt >= :since")
    fun observeActiveDaysSince(since: Long): Flow<Int>
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE sourceId = :sourceId AND mangaId = :mangaId ORDER BY updatedAt DESC")
    fun observeForManga(sourceId: String, mangaId: String): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE sourceId = :sourceId AND chapterId = :chapterId LIMIT 1")
    suspend fun find(sourceId: String, chapterId: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE sourceId = :sourceId AND chapterId = :chapterId LIMIT 1")
    fun observeOne(sourceId: String, chapterId: String): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE state IN ('QUEUED', 'DOWNLOADING') ORDER BY createdAt ASC")
    suspend fun queued(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Query("UPDATE downloads SET pageCount = :pageCount, updatedAt = :updatedAt WHERE sourceId = :sourceId AND chapterId = :chapterId")
    suspend fun updatePageCount(
        sourceId: String,
        chapterId: String,
        pageCount: Int,
        updatedAt: Long,
    )

    @Query("UPDATE downloads SET state = :state, error = :error, updatedAt = :updatedAt WHERE sourceId = :sourceId AND chapterId = :chapterId")
    suspend fun updateState(
        sourceId: String,
        chapterId: String,
        state: String,
        error: String?,
        updatedAt: Long,
    )

    /** Compare-and-set claim: only a queued chapter can start downloading. */
    @Query(
        "UPDATE downloads SET state = 'DOWNLOADING', error = NULL, updatedAt = :updatedAt " +
            "WHERE sourceId = :sourceId AND chapterId = :chapterId AND state = 'QUEUED'",
    )
    suspend fun claimQueued(sourceId: String, chapterId: String, updatedAt: Long): Int

    /**
     * Compare-and-set adoption of a DOWNLOADING row left behind by a dead process or a stopped
     * worker. In-process duplicate workers are already excluded by DownloadCoordinator ownership.
     */
    @Query(
        "UPDATE downloads SET state = 'DOWNLOADING', error = NULL, updatedAt = :updatedAt " +
            "WHERE sourceId = :sourceId AND chapterId = :chapterId AND state = 'DOWNLOADING'",
    )
    suspend fun reclaimDownloading(sourceId: String, chapterId: String, updatedAt: Long): Int

    /** Pauses only active rows; completed/failed/paused rows are never rewritten. */
    @Query(
        "UPDATE downloads SET state = :state, error = :error, updatedAt = :updatedAt " +
            "WHERE sourceId = :sourceId AND chapterId = :chapterId " +
            "AND state IN ('QUEUED', 'DOWNLOADING')",
    )
    suspend fun updateStateIfActive(
        sourceId: String,
        chapterId: String,
        state: String,
        error: String?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE downloads SET pageCount = :pageCount, updatedAt = :updatedAt " +
            "WHERE sourceId = :sourceId AND chapterId = :chapterId AND state = 'DOWNLOADING'",
    )
    suspend fun updatePageCountIfDownloading(
        sourceId: String,
        chapterId: String,
        pageCount: Int,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE downloads SET downloadedPages = :downloadedPages, bytes = :bytes, pageFiles = :pageFiles, " +
            "state = :state, error = :error, updatedAt = :updatedAt " +
            "WHERE sourceId = :sourceId AND chapterId = :chapterId AND state = 'DOWNLOADING'",
    )
    suspend fun updateProgressIfDownloading(
        sourceId: String,
        chapterId: String,
        downloadedPages: Int,
        bytes: Long,
        pageFiles: List<String>,
        state: String,
        error: String?,
        updatedAt: Long,
    ): Int

    /** Compare-and-set progress/state transition guarded by one expected current state. */
    @Query(
        "UPDATE downloads SET downloadedPages = :downloadedPages, bytes = :bytes, pageFiles = :pageFiles, " +
            "state = :state, error = :error, updatedAt = :updatedAt " +
            "WHERE sourceId = :sourceId AND chapterId = :chapterId AND state = :expectedState",
    )
    suspend fun updateProgressIfState(
        sourceId: String,
        chapterId: String,
        expectedState: String,
        downloadedPages: Int,
        bytes: Long,
        pageFiles: List<String>,
        state: String,
        error: String?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE downloads SET downloadedPages = :downloadedPages, bytes = :bytes, pageFiles = :pageFiles, " +
            "state = :state, error = :error, updatedAt = :updatedAt " +
            "WHERE sourceId = :sourceId AND chapterId = :chapterId",
    )
    suspend fun updateProgress(
        sourceId: String,
        chapterId: String,
        downloadedPages: Int,
        bytes: Long,
        pageFiles: List<String>,
        state: String,
        error: String?,
        updatedAt: Long,
    )

    @Query("DELETE FROM downloads WHERE sourceId = :sourceId AND chapterId = :chapterId")
    suspend fun delete(sourceId: String, chapterId: String)

    @Query("SELECT COUNT(*) FROM downloads WHERE state = 'COMPLETED'")
    fun observeCompletedCount(): Flow<Int>
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY lastUsedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun delete(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clear()

    @Query("DELETE FROM search_history WHERE query NOT IN (SELECT query FROM search_history ORDER BY lastUsedAt DESC LIMIT 20)")
    suspend fun trim()
}
