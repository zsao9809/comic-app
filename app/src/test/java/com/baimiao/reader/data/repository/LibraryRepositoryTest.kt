package com.baimiao.reader.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.data.local.BaimiaoDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryRepositoryTest {
    private lateinit var database: BaimiaoDatabase
    private lateinit var repository: LibraryRepository
    private var now = 1_000L

    private val manga = Manga(
        sourceId = "test",
        id = "manga-1",
        title = "山月记",
        description = "一段简介",
        coverUrl = "https://example.invalid/cover.jpg",
        author = "沈砚",
        tags = listOf("奇幻", "水墨"),
        latestChapter = "12",
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BaimiaoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LibraryRepository(
            libraryDao = database.libraryDao(),
            progressDao = database.chapterProgressDao(),
            time = TimeProvider { now },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `add preserves original metadata and is idempotent`() = runTest {
        repository.add(manga)
        now = 2_000L
        repository.add(manga.copy(latestChapter = "13"))

        val items = repository.observeLibrary().first()
        assertEquals(1, items.size)
        assertEquals("13", items.single().manga.latestChapter)
        assertEquals(1_000L, items.single().addedAt)
    }

    @Test
    fun `toggle adds and removes follow state`() = runTest {
        assertFalse(repository.isFollowed("test", "manga-1"))
        assertTrue(repository.toggle(manga))
        assertTrue(repository.isFollowed("test", "manga-1"))
        assertTrue(repository.observeIsFollowed("test", "manga-1").first())
        assertFalse(repository.toggle(manga))
        assertFalse(repository.observeIsFollowed("test", "manga-1").first())
    }

    @Test
    fun `library combines stored manga with latest reading progress`() = runTest {
        repository.add(manga)
        val chapter = com.baimiao.reader.core.model.Chapter(
            sourceId = "test",
            id = "chapter-3",
            mangaId = "manga-1",
            title = "第三话",
            pageCount = 10,
        )
        val reading = ReadingRepository(database, TimeProvider { now })
        reading.saveProgress(manga, chapter, pageIndex = 4, pageCount = 10)

        val item = repository.observeLibrary().first().single()

        assertEquals("第三话", item.lastReadChapterTitle)
        assertEquals(4, item.lastReadPage)
        assertEquals(0.5f, item.progress, 0.001f)
    }

    @Test
    fun `updateMetadata refreshes source fields without changing addedAt`() = runTest {
        repository.add(manga)
        now = 5_000L
        repository.updateMetadata(manga.copy(title = "山月记 新装版", latestChapter = "15"))

        val item = repository.observeLibrary().first().single()
        assertEquals("山月记 新装版", item.manga.title)
        assertEquals(1_000L, item.addedAt)
        assertEquals(1_000L, item.updatedAt)
    }
}
