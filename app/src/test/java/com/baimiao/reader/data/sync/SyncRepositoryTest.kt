package com.baimiao.reader.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.local.ChapterProgressEntity
import com.baimiao.reader.data.local.DownloadEntity
import com.baimiao.reader.data.local.HistoryEntity
import com.baimiao.reader.data.local.LibraryEntity
import com.baimiao.reader.data.local.SearchHistoryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncRepositoryTest {
    private lateinit var database: BaimiaoDatabase
    private lateinit var repository: SyncRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BaimiaoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SyncRepository(database, TimeProvider { 9_000L })
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun library(
        sourceId: String = "dongman",
        mangaId: String = "m1",
        title: String = "本地作品",
        updatedAt: Long = 200L,
        addedAt: Long = 100L,
    ) = LibraryEntity(
        sourceId = sourceId,
        mangaId = mangaId,
        title = title,
        altTitle = "Alt-$title",
        description = "简介-$title",
        coverUrl = "https://cover/$mangaId",
        author = "作者",
        artist = "画师",
        status = "ongoing",
        contentRating = "safe",
        tags = listOf("奇幻", "冒险"),
        year = 2024,
        originalLanguage = "zh",
        availableLanguages = listOf("zh", "en"),
        latestChapter = "第 10 话",
        addedAt = addedAt,
        updatedAt = updatedAt,
    )

    private fun history(
        sourceId: String = "dongman",
        mangaId: String = "m1",
        title: String = "本地历史",
        updatedAt: Long = 200L,
        pageIndex: Int = 1,
        pageCount: Int = 10,
    ) = HistoryEntity(
        sourceId = sourceId,
        mangaId = mangaId,
        mangaTitle = title,
        coverUrl = "https://history/$mangaId",
        chapterId = "c-$mangaId",
        chapterTitle = "本地章节",
        chapterNumber = "1",
        pageIndex = pageIndex,
        pageCount = pageCount,
        updatedAt = updatedAt,
    )

    private fun progress(
        sourceId: String = "dongman",
        chapterId: String = "c-m1",
        mangaId: String = "m1",
        mangaTitle: String = "本地进度",
        chapterTitle: String = "本地章节",
        updatedAt: Long = 200L,
        completed: Boolean = false,
    ) = ChapterProgressEntity(
        sourceId = sourceId,
        chapterId = chapterId,
        mangaId = mangaId,
        mangaTitle = mangaTitle,
        chapterTitle = chapterTitle,
        pageIndex = 1,
        pageCount = 10,
        completed = completed,
        updatedAt = updatedAt,
    )

    private fun remoteBookshelf(
        id: String = "m1",
        title: String = "云端新作品",
        updatedAt: Long = 300L,
        addedAt: Long = 50L,
        followedCount: Int? = 999,
        comicUpdatedAt: Long? = 7777L,
    ) = BookshelfRecord(
        comic = ComicRecord(
            sourceId = "dongman",
            id = id,
            title = title,
            status = "completed",
            contentRating = "suggestive",
            altTitle = "云端Alt",
            description = "云端简介",
            coverUrl = "https://cloud/$id",
            author = "云端作者",
            artist = "云端画师",
            tags = listOf("云端标签"),
            year = 2023,
            originalLanguage = "ja",
            availableLanguages = listOf("ja"),
            latestChapter = "第 99 话",
            followedCount = followedCount,
            updatedAt = comicUpdatedAt,
        ),
        addedAt = addedAt,
        updatedAt = updatedAt,
    )

    private fun remoteHistory(
        mangaId: String = "m1",
        title: String = "云端历史",
        updatedAt: Long = 300L,
        pageIndex: Int = 4,
        pageCount: Int = 20,
    ) = HistoryRecord(
        sourceId = "dongman",
        mangaId = mangaId,
        comicTitle = title,
        chapterId = "c-$mangaId",
        chapterTitle = "第 99 话",
        pageIndex = pageIndex,
        pageCount = pageCount,
        updatedAt = updatedAt,
        comicAuthor = "桌面作者",
        comicCoverUrl = "https://desktop/cover/$mangaId",
        comicDescription = "桌面简介",
        comicStatus = "ongoing",
        comicTags = listOf("桌面标签"),
        chapterNumber = "99",
        chapterIndex = 98,
        verticalOffset = 333,
    )

    private fun remoteProgress(
        sourceId: String = "dongman",
        chapterId: String = "c-m1",
        title: String = "云端进度",
        updatedAt: Long = 300L,
    ) = ChapterProgressRecord(
        sourceId = sourceId,
        chapterId = chapterId,
        mangaId = "m1",
        mangaTitle = "云端作品",
        chapterTitle = title,
        pageIndex = 5,
        pageCount = 20,
        completed = true,
        updatedAt = updatedAt,
        verticalOffset = 222,
        markedRead = true,
    )

    private fun installFailTrigger(table: String, column: String, value: String) {
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_${table}_${System.nanoTime()} BEFORE INSERT ON $table " +
                "WHEN NEW.$column = '$value' BEGIN SELECT RAISE(ABORT, 'injected failure'); END",
        )
    }

    private suspend fun expectFailure(block: suspend () -> Unit): Throwable {
        try {
            block()
        } catch (e: Throwable) {
            return e
        }
        throw AssertionError("Expected failure")
    }

    @Test
    fun `export maps Android entities with protocol field names and defaults`(): Unit = runTest {
        database.libraryDao().upsert(library())
        database.historyDao().upsert(history())
        database.chapterProgressDao().upsert(progress(completed = true))

        val pkg = repository.exportPackage(nowMillis = 999L)

        assertEquals(SOURCE_ANDROID, pkg.source)
        assertEquals(999L, pkg.exportedAt)
        assertEquals(SyncCounts(1, 1, 1), pkg.counts)

        val shelf = pkg.bookshelf.single()
        assertEquals("dongman", shelf.comic.sourceId)
        assertEquals("m1", shelf.comic.id)
        assertEquals("本地作品", shelf.comic.title)
        assertEquals("Alt-本地作品", shelf.comic.altTitle)
        assertEquals("简介-本地作品", shelf.comic.description)
        assertEquals("https://cover/m1", shelf.comic.coverUrl)
        assertEquals("作者", shelf.comic.author)
        assertEquals("画师", shelf.comic.artist)
        assertEquals("ongoing", shelf.comic.status)
        assertEquals("safe", shelf.comic.contentRating)
        assertEquals(listOf("奇幻", "冒险"), shelf.comic.tags)
        assertEquals(2024, shelf.comic.year)
        assertEquals("zh", shelf.comic.originalLanguage)
        assertEquals(listOf("zh", "en"), shelf.comic.availableLanguages)
        assertEquals("第 10 话", shelf.comic.latestChapter)
        assertNull(shelf.comic.followedCount)
        assertNull(shelf.comic.updatedAt)
        assertEquals(100L, shelf.addedAt)
        assertEquals(200L, shelf.updatedAt)

        val history = pkg.history.single()
        assertEquals("dongman", history.sourceId)
        assertEquals("m1", history.mangaId)
        assertEquals("本地历史", history.comicTitle)
        assertEquals("https://history/m1", history.comicCoverUrl)
        assertNull(history.comicAuthor)
        assertNull(history.comicDescription)
        assertEquals("unknown", history.comicStatus)
        assertEquals(emptyList<String>(), history.comicTags)
        assertEquals("c-m1", history.chapterId)
        assertEquals("本地章节", history.chapterTitle)
        assertEquals("1", history.chapterNumber)
        assertEquals(0, history.chapterIndex)
        assertEquals(1, history.pageIndex)
        assertEquals(10, history.pageCount)
        assertEquals(0, history.verticalOffset)
        assertEquals(200L, history.updatedAt)

        val progress = pkg.chapterProgress.single()
        assertEquals("dongman", progress.sourceId)
        assertEquals("c-m1", progress.chapterId)
        assertEquals("m1", progress.mangaId)
        assertEquals("本地进度", progress.mangaTitle)
        assertEquals("本地章节", progress.chapterTitle)
        assertEquals(1, progress.pageIndex)
        assertEquals(10, progress.pageCount)
        assertEquals(0, progress.verticalOffset)
        assertTrue(progress.completed)
        assertEquals(false, progress.markedRead)
        assertEquals(200L, progress.updatedAt)

        // Encodes and decodes as the same protocol package.
        assertEquals(pkg, SyncCodec.decode(SyncCodec.encode(pkg)))
    }

    @Test
    fun `empty database exports empty package`(): Unit = runTest {
        val pkg = repository.exportPackage(nowMillis = 55L)
        assertEquals(SyncPackage(source = SOURCE_ANDROID, exportedAt = 55L), pkg)
        assertEquals(SyncCounts(0, 0, 0), pkg.counts)
    }

    @Test
    fun `export includes only the three sync tables and preserves preview source ids`(): Unit = runTest {
        database.libraryDao().upsert(library(sourceId = "jmcomic", mangaId = "jm-1", title = "预览作品"))
        database.searchHistoryDao().upsert(SearchHistoryEntity("secret-search-query", 1L))
        database.downloadDao().upsert(
            DownloadEntity(
                sourceId = "jmcomic",
                chapterId = "dl-c",
                mangaId = "jm-1",
                mangaTitle = "下载独占作品",
                chapterTitle = "下载章节",
                pageCount = 3,
                createdAt = 1L,
                updatedAt = 2L,
            ),
        )

        val pkg = repository.exportPackage(nowMillis = 123L)
        val json = SyncCodec.encode(pkg)

        assertEquals(SyncCounts(1, 0, 0), pkg.counts)
        assertEquals("jmcomic", pkg.bookshelf.single().comic.sourceId)
        assertEquals("jm-1", pkg.bookshelf.single().comic.id)
        assertFalse(json.contains("secret-search-query"))
        assertFalse(json.contains("下载独占作品"))
        assertFalse(json.contains("downloads"))
    }

    @Test
    fun `merge inserts missing records and ignores unsupported desktop fields`(): Unit = runTest {
        val pkg = SyncPackage(
            source = "windows",
            exportedAt = 123L,
            bookshelf = listOf(remoteBookshelf()),
            history = listOf(remoteHistory()),
            chapterProgress = listOf(remoteProgress()),
        )

        val outcome = repository.mergePackage(pkg)

        assertEquals(SyncCounts(1, 1, 1), outcome.sourceCounts)
        assertEquals(SyncCounts(1, 1, 1), outcome.localCounts)
        assertEquals(3, outcome.inserted)
        assertEquals(0, outcome.replaced)
        assertEquals(0, outcome.skipped)

        val shelf = database.libraryDao().find("dongman", "m1")!!
        assertEquals("云端新作品", shelf.title)
        assertEquals("completed", shelf.status)
        assertEquals("suggestive", shelf.contentRating)
        assertEquals(listOf("云端标签"), shelf.tags)
        assertEquals(50L, shelf.addedAt)
        assertEquals(300L, shelf.updatedAt)

        val history = database.historyDao().find("dongman", "m1")!!
        assertEquals("云端历史", history.mangaTitle)
        assertEquals("https://desktop/cover/m1", history.coverUrl)
        assertEquals("c-m1", history.chapterId)
        assertEquals("第 99 话", history.chapterTitle)
        assertEquals("99", history.chapterNumber)
        assertEquals(4, history.pageIndex)
        assertEquals(20, history.pageCount)
        assertEquals(300L, history.updatedAt)

        val progress = database.chapterProgressDao().find("dongman", "c-m1")!!
        assertEquals("云端作品", progress.mangaTitle)
        assertEquals("云端进度", progress.chapterTitle)
        assertEquals(5, progress.pageIndex)
        assertEquals(20, progress.pageCount)
        assertTrue(progress.completed)
        assertEquals(300L, progress.updatedAt)

        // Re-export falls back to Android defaults for fields Android cannot store.
        val exported = repository.exportPackage(nowMillis = 400L)
        assertNull(exported.bookshelf.single().comic.followedCount)
        assertNull(exported.bookshelf.single().comic.updatedAt)
        val exportedHistory = exported.history.single()
        assertNull(exportedHistory.comicAuthor)
        assertNull(exportedHistory.comicDescription)
        assertEquals("unknown", exportedHistory.comicStatus)
        assertEquals(emptyList<String>(), exportedHistory.comicTags)
        assertEquals(0, exportedHistory.chapterIndex)
        assertEquals(0, exportedHistory.verticalOffset)
        assertEquals("https://desktop/cover/m1", exportedHistory.comicCoverUrl)
        val exportedProgress = exported.chapterProgress.single()
        assertEquals(0, exportedProgress.verticalOffset)
        assertEquals(false, exportedProgress.markedRead)
        assertTrue(exportedProgress.completed)
    }

    @Test
    fun `merge applies strict LWW per key with whole-record replacement`(): Unit = runTest {
        database.libraryDao().upsert(library(title = "本地作品"))
        database.historyDao().upsert(history(title = "本地历史"))
        database.chapterProgressDao().upsert(progress(mangaTitle = "本地进度", chapterTitle = "本地章节"))

        val older = SyncPackage(
            bookshelf = listOf(remoteBookshelf(title = "更旧作品", updatedAt = 199L, addedAt = 1L)),
            history = listOf(remoteHistory(title = "更旧历史", updatedAt = 199L)),
            chapterProgress = listOf(remoteProgress(title = "更旧进度", updatedAt = 199L)),
        )
        val olderOutcome = repository.mergePackage(older)
        assertEquals(0, olderOutcome.inserted)
        assertEquals(0, olderOutcome.replaced)
        assertEquals(3, olderOutcome.skipped)
        assertEquals("本地作品", database.libraryDao().find("dongman", "m1")!!.title)
        assertEquals("本地历史", database.historyDao().find("dongman", "m1")!!.mangaTitle)
        assertEquals("本地章节", database.chapterProgressDao().find("dongman", "c-m1")!!.chapterTitle)

        val equal = SyncPackage(
            bookshelf = listOf(remoteBookshelf(title = "平局作品", updatedAt = 200L, addedAt = 2L)),
            history = listOf(remoteHistory(title = "平局历史", updatedAt = 200L)),
            chapterProgress = listOf(remoteProgress(title = "平局进度", updatedAt = 200L)),
        )
        val equalOutcome = repository.mergePackage(equal)
        assertEquals(0, equalOutcome.replaced)
        assertEquals(3, equalOutcome.skipped)
        // Ties keep local entirely, including addedAt and titles.
        val stillLocal = database.libraryDao().find("dongman", "m1")!!
        assertEquals("本地作品", stillLocal.title)
        assertEquals(100L, stillLocal.addedAt)
        assertEquals("本地历史", database.historyDao().find("dongman", "m1")!!.mangaTitle)
        assertEquals("本地章节", database.chapterProgressDao().find("dongman", "c-m1")!!.chapterTitle)

        val newer = SyncPackage(
            bookshelf = listOf(remoteBookshelf(title = "更新作品", updatedAt = 201L, addedAt = 50L)),
            history = listOf(remoteHistory(title = "更新历史", updatedAt = 201L)),
            chapterProgress = listOf(remoteProgress(title = "更新进度", updatedAt = 201L)),
        )
        val newerOutcome = repository.mergePackage(newer)
        assertEquals(3, newerOutcome.replaced)
        assertEquals(0, newerOutcome.inserted)
        assertEquals(0, newerOutcome.skipped)
        val replacedShelf = database.libraryDao().find("dongman", "m1")!!
        assertEquals("更新作品", replacedShelf.title)
        assertEquals("completed", replacedShelf.status)
        assertEquals(50L, replacedShelf.addedAt)
        assertEquals(201L, replacedShelf.updatedAt)
        val replacedHistory = database.historyDao().find("dongman", "m1")!!
        assertEquals("更新历史", replacedHistory.mangaTitle)
        assertEquals(201L, replacedHistory.updatedAt)
        val replacedProgress = database.chapterProgressDao().find("dongman", "c-m1")!!
        assertEquals("更新进度", replacedProgress.chapterTitle)
        assertTrue(replacedProgress.completed)
        assertEquals(201L, replacedProgress.updatedAt)
    }

    @Test
    fun `merge keeps local-only rows and applies tables independently`(): Unit = runTest {
        database.libraryDao().upsert(library(mangaId = "local-only", title = "仅本地", updatedAt = 100L))
        database.libraryDao().upsert(library(mangaId = "m1", title = "本地旧", updatedAt = 50L))
        database.libraryDao().upsert(library(sourceId = "other", mangaId = "m1", title = "其他来源", updatedAt = 10L))

        val outcome = repository.mergePackage(
            SyncPackage(
                bookshelf = listOf(remoteBookshelf(id = "m1", title = "更新", updatedAt = 60L)),
                history = listOf(remoteHistory(mangaId = "m2", title = "新历史", updatedAt = 60L)),
            ),
        )

        assertEquals(SyncCounts(1, 1, 0), outcome.sourceCounts)
        assertEquals(SyncCounts(3, 1, 0), outcome.localCounts)
        // Only the incoming history row is new; the incoming bookshelf row replaces the older one.
        assertEquals(1, outcome.inserted)
        assertEquals(1, outcome.replaced)
        assertEquals(0, outcome.skipped)
        val library = database.libraryDao().all().associateBy { it.sourceId to it.mangaId }
        assertEquals(setOf("dongman" to "local-only", "dongman" to "m1", "other" to "m1"), library.keys)
        assertEquals("仅本地", library["dongman" to "local-only"]!!.title)
        assertEquals("更新", library["dongman" to "m1"]!!.title)
        assertEquals("其他来源", library["other" to "m1"]!!.title)
        assertNotNull(database.historyDao().find("dongman", "m2"))
        assertNull(database.historyDao().find("dongman", "m1"))
        assertNull(database.chapterProgressDao().find("dongman", "c-m1"))
    }

    @Test
    fun `merge validates before transaction, handles duplicate keys last-wins and rolls back on failure`(): Unit = runTest {
        installFailTrigger("history", "mangaId", "fail-history")

        // Invalid package: valid bookshelf record must not be inserted.
        val invalid = SyncPackage(
            bookshelf = listOf(remoteBookshelf(id = "should-not-insert", updatedAt = 500L)),
            history = listOf(remoteHistory(mangaId = "m-bad", updatedAt = 10L, pageIndex = 10, pageCount = 10)),
        )
        val validationError = expectFailure { repository.mergePackage(invalid) }
        assertTrue(validationError is SyncException)
        assertTrue(validationError.message.orEmpty().contains("pageIndex") || validationError.message.orEmpty().contains("同步包"))
        assertNull(database.libraryDao().find("dongman", "should-not-insert"))
        assertNull(database.historyDao().find("dongman", "m-bad"))

        // Duplicate keys in a directly constructed package: last occurrence wins.
        val duplicate = SyncPackage(
            history = listOf(
                remoteHistory(mangaId = "dup", title = "first", updatedAt = 10L),
                remoteHistory(mangaId = "dup", title = "second", updatedAt = 20L),
            ),
        )
        val dupOutcome = repository.mergePackage(duplicate)
        assertEquals(SyncCounts(0, 1, 0), dupOutcome.sourceCounts)
        assertEquals(1, dupOutcome.inserted)
        assertEquals("second", database.historyDao().find("dongman", "dup")!!.mangaTitle)

        // Invalid first duplicate still rejects the whole package.
        val badDuplicate = SyncPackage(
            history = listOf(
                remoteHistory(mangaId = "dup-bad", updatedAt = 10L).copy(comicStatus = "bad"),
                remoteHistory(mangaId = "dup-bad", updatedAt = 20L),
            ),
        )
        assertTrue(expectFailure { repository.mergePackage(badDuplicate) } is SyncException)
        assertNull(database.historyDao().find("dongman", "dup-bad"))

        // Transaction failure rolls back the earlier insert in the same merge transaction.
        val failing = SyncPackage(
            bookshelf = listOf(remoteBookshelf(id = "new-shelf", updatedAt = 500L)),
            history = listOf(remoteHistory(mangaId = "fail-history", updatedAt = 500L)),
        )
        val dbError = expectFailure { repository.mergePackage(failing) }
        assertTrue(dbError !is SyncException)
        assertNull(database.libraryDao().find("dongman", "new-shelf"))
        assertNull(database.historyDao().find("dongman", "fail-history"))
    }

    @Test
    fun `overwrite clears and imports three tables preserving keys and timestamps while keeping other tables`(): Unit = runTest {
        database.libraryDao().upsert(library(mangaId = "old", title = "旧书架"))
        database.historyDao().upsert(history(mangaId = "old", title = "旧历史"))
        database.chapterProgressDao().upsert(progress(chapterId = "old", chapterTitle = "旧进度"))
        database.searchHistoryDao().upsert(SearchHistoryEntity("keep-query", 42L))
        database.downloadDao().upsert(
            DownloadEntity(
                sourceId = "dongman",
                chapterId = "dl-c1",
                mangaId = "dl-m1",
                mangaTitle = "下载作品",
                chapterTitle = "下载章节",
                pageCount = 5,
                createdAt = 1L,
                updatedAt = 2L,
            ),
        )

        val importedShelf = remoteBookshelf(id = "m1", title = "导入作品", updatedAt = 222L, addedAt = 111L)
        val importedHistory = remoteHistory(mangaId = "m1", title = "导入历史", updatedAt = 333L)
        val importedProgress = remoteProgress(sourceId = "imported-source", chapterId = "c-m1", title = "导入进度", updatedAt = 444L)
        val pkg = SyncPackage(
            source = "windows",
            exportedAt = 500L,
            bookshelf = listOf(importedShelf),
            history = listOf(importedHistory),
            chapterProgress = listOf(importedProgress),
        )

        val counts = repository.overwritePackage(pkg)

        assertEquals(SyncCounts(1, 1, 1), counts)
        assertEquals(1, database.libraryDao().all().size)
        val shelf = database.libraryDao().find("dongman", "m1")!!
        assertEquals("导入作品", shelf.title)
        assertEquals(111L, shelf.addedAt)
        assertEquals(222L, shelf.updatedAt)
        assertNull(database.libraryDao().find("dongman", "old"))

        assertEquals(1, database.historyDao().all().size)
        val history = database.historyDao().find("dongman", "m1")!!
        assertEquals("导入历史", history.mangaTitle)
        assertEquals(333L, history.updatedAt)
        assertNull(database.historyDao().find("dongman", "old"))

        assertEquals(1, database.chapterProgressDao().all().size)
        val progress = database.chapterProgressDao().find("imported-source", "c-m1")!!
        assertEquals("导入进度", progress.chapterTitle)
        assertEquals(444L, progress.updatedAt)
        assertNull(database.chapterProgressDao().find("dongman", "old"))

        // Unrelated tables are untouched.
        assertEquals(listOf("keep-query"), database.searchHistoryDao().observeRecent(10).first().map { it.query })
        assertNotNull(database.downloadDao().find("dongman", "dl-c1"))
        assertEquals(1, database.downloadDao().observeAll().first().size)

        // Exported package after overwrite reflects Android defaults for unsupported fields.
        val exported = repository.exportPackage(nowMillis = 600L)
        assertEquals(SyncCounts(1, 1, 1), exported.counts)
        assertEquals(emptyList<String>(), exported.history.single().comicTags)
        assertEquals("https://desktop/cover/m1", exported.history.single().comicCoverUrl)
    }

    @Test
    fun `overwrite rolls back clear and inserts on transaction failure`(): Unit = runTest {
        database.libraryDao().upsert(library(mangaId = "old-shelf", title = "原书架"))
        database.historyDao().upsert(history(mangaId = "old-history", title = "原历史"))
        database.chapterProgressDao().upsert(progress(chapterId = "old-progress", chapterTitle = "原进度"))
        database.searchHistoryDao().upsert(SearchHistoryEntity("keep-query", 42L))
        database.downloadDao().upsert(
            DownloadEntity(
                sourceId = "dongman",
                chapterId = "dl-c1",
                mangaId = "dl-m1",
                mangaTitle = "下载作品",
                chapterTitle = "下载章节",
                pageCount = 5,
                createdAt = 1L,
                updatedAt = 2L,
            ),
        )
        installFailTrigger("chapter_progress", "sourceId", "boom")

        val pkg = SyncPackage(
            bookshelf = listOf(remoteBookshelf(id = "new-shelf", title = "新书架", updatedAt = 500L)),
            history = listOf(remoteHistory(mangaId = "new-history", title = "新历史", updatedAt = 500L)),
            chapterProgress = listOf(remoteProgress(sourceId = "boom", chapterId = "new-progress", updatedAt = 500L)),
        )

        val error = expectFailure { repository.overwritePackage(pkg) }
        assertTrue(error !is SyncException)

        // Everything rolled back to the pre-overwrite state.
        assertEquals(listOf("old-shelf"), database.libraryDao().all().map { it.mangaId })
        assertEquals(listOf("old-history"), database.historyDao().all().map { it.mangaId })
        assertEquals(listOf("old-progress"), database.chapterProgressDao().all().map { it.chapterId })
        assertNull(database.libraryDao().find("dongman", "new-shelf"))
        assertNull(database.historyDao().find("dongman", "new-history"))
        assertNull(database.chapterProgressDao().find("boom", "new-progress"))
        assertEquals(listOf("keep-query"), database.searchHistoryDao().observeRecent(10).first().map { it.query })
        assertNotNull(database.downloadDao().find("dongman", "dl-c1"))
    }

    @Test
    fun `clear local sync data clears only the three sync tables`(): Unit = runTest {
        database.libraryDao().upsert(library())
        database.historyDao().upsert(history())
        database.chapterProgressDao().upsert(progress())
        database.searchHistoryDao().upsert(SearchHistoryEntity("keep-query", 42L))
        database.downloadDao().upsert(
            DownloadEntity(
                sourceId = "dongman",
                chapterId = "dl-c1",
                mangaId = "dl-m1",
                mangaTitle = "下载作品",
                chapterTitle = "下载章节",
                pageCount = 5,
                createdAt = 1L,
                updatedAt = 2L,
            ),
        )

        repository.clearLocalSyncData()

        assertTrue(database.libraryDao().all().isEmpty())
        assertTrue(database.historyDao().all().isEmpty())
        assertTrue(database.chapterProgressDao().all().isEmpty())
        assertEquals(listOf("keep-query"), database.searchHistoryDao().observeRecent(10).first().map { it.query })
        assertNotNull(database.downloadDao().find("dongman", "dl-c1"))
        assertEquals(SyncCounts(0, 0, 0), repository.exportPackage(nowMillis = 1L).counts)
    }
}
