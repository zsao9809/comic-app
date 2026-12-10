package com.baimiao.reader.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseDaoTest {
    private lateinit var database: BaimiaoDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BaimiaoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `download list converter round trips and progress updates`() = runTest {
        val dao = database.downloadDao()
        val entity = DownloadEntity(
            sourceId = "test",
            chapterId = "ch-1",
            mangaId = "manga-1",
            mangaTitle = "山月记",
            chapterTitle = "第一话",
            chapterNumber = "1",
            pageCount = 12,
            createdAt = 10,
            updatedAt = 10,
        )
        dao.upsert(entity)
        dao.updateProgress(
            sourceId = "test",
            chapterId = "ch-1",
            downloadedPages = 2,
            bytes = 1024,
            pageFiles = listOf("page_0001.jpg", "page_0002.png"),
            state = DownloadState.COMPLETED.name,
            error = null,
            updatedAt = 20,
        )

        val loaded = dao.find("test", "ch-1")!!
        assertEquals(
            listOf("page_0001.jpg", "page_0002.png"),
            loaded.pageFiles,
        )
        assertEquals(DownloadState.COMPLETED.name, loaded.state)
        assertEquals(1024L, loaded.bytes)
        assertEquals(1, dao.observeCompletedCount().first())
    }

    @Test
    fun `search history is ordered trimmed and deletable`() = runTest {
        val dao = database.searchHistoryDao()
        dao.upsert(SearchHistoryEntity("first", 10))
        dao.upsert(SearchHistoryEntity("second", 20))
        dao.upsert(SearchHistoryEntity("first", 30))

        assertEquals(listOf("first", "second"), dao.observeRecent(10).first().map { it.query })

        repeat(25) { dao.upsert(SearchHistoryEntity("query-$it", 100L + it)) }
        dao.trim()

        assertEquals(20, dao.observeRecent(50).first().size)
        assertNull(dao.observeRecent(50).first().firstOrNull { it.query == "second" })

        dao.delete("query-24")
        assertTrue(dao.observeRecent(50).first().none { it.query == "query-24" })
        dao.clear()
        assertTrue(dao.observeRecent(50).first().isEmpty())
    }

    @Test
    fun `library retains composite identity`() = runTest {
        val dao = database.libraryDao()
        val base = LibraryEntity(
            sourceId = "source-a",
            mangaId = "same-id",
            title = "A",
            status = "ongoing",
            contentRating = "safe",
            addedAt = 1,
            updatedAt = 1,
        )
        dao.upsert(base)
        dao.upsert(base.copy(sourceId = "source-b", title = "B"))

        assertEquals(2, dao.observeCount().first())
        assertEquals("A", dao.find("source-a", "same-id")!!.title)
        assertEquals("B", dao.find("source-b", "same-id")!!.title)
    }
}
