package com.baimiao.reader.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.data.local.BaimiaoDatabase
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReadingRepositoryTest {
    private lateinit var database: BaimiaoDatabase
    private lateinit var repository: ReadingRepository
    private lateinit var libraryRepository: LibraryRepository
    private var now = 1_766_000_000_000L

    private val manga = Manga(
        sourceId = "test",
        id = "manga-1",
        title = "山海之间",
        author = "测试作者",
        coverUrl = null,
        latestChapter = "3",
    )
    private val chapter = Chapter(
        sourceId = "test",
        id = "chapter-3",
        mangaId = "manga-1",
        title = "第三话",
        number = "3",
        pageCount = 3,
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BaimiaoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val time = TimeProvider { now }
        repository = ReadingRepository(
            database = database,
            time = time,
            zoneId = ZoneId.of("Asia/Shanghai"),
        )
        libraryRepository = LibraryRepository(
            libraryDao = database.libraryDao(),
            progressDao = database.chapterProgressDao(),
            time = time,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saving progress writes history and marks final page complete`() = runTest {
        repository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)

        val partial = repository.observeHistory().first().single()
        assertEquals(1, partial.pageIndex)
        assertEquals(3, partial.pageCount)
        assertFalse(database.chapterProgressDao().find("test", "chapter-3")!!.completed)

        repository.saveProgress(manga, chapter, pageIndex = 2, pageCount = 3)

        val completed = database.chapterProgressDao().find("test", "chapter-3")!!
        assertTrue(completed.completed)
        assertEquals(2, completed.pageIndex)
        assertEquals("山海之间", completed.mangaTitle)
    }

    @Test
    fun `rereading an old page never clears completion`() = runTest {
        repository.saveProgress(manga, chapter, pageIndex = 2, pageCount = 3)
        repository.saveProgress(manga, chapter, pageIndex = 0, pageCount = 3)

        val progress = database.chapterProgressDao().find("test", "chapter-3")!!
        assertTrue(progress.completed)
        assertEquals(0, progress.pageIndex)
        assertEquals(0, repository.resumePage("test", "chapter-3"))
    }

    @Test
    fun `completed chapter resumes from first page`() = runTest {
        repository.saveProgress(manga, chapter, pageIndex = 2, pageCount = 3)

        val progress = database.chapterProgressDao().find("test", "chapter-3")!!
        assertTrue(progress.completed)
        assertEquals(2, progress.pageIndex)
        assertEquals(0, repository.resumePage("test", "chapter-3"))
    }

    @Test
    fun `partial chapter resumes from saved page`() = runTest {
        repository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)

        assertFalse(database.chapterProgressDao().find("test", "chapter-3")!!.completed)
        assertEquals(1, repository.resumePage("test", "chapter-3"))
    }

    @Test
    fun `resume page clamps missing progress to zero`() = runTest {
        assertEquals(0, repository.resumePage("test", "missing"))
    }

    @Test
    fun `history is ordered by most recent update`() = runTest {
        val secondManga = manga.copy(id = "manga-2", title = "第二本")
        val secondChapter = chapter.copy(id = "chapter-2", mangaId = "manga-2", title = "第一话")

        repository.saveProgress(manga, chapter, pageIndex = 0, pageCount = 3)
        now += 60_000L
        repository.saveProgress(secondManga, secondChapter, pageIndex = 0, pageCount = 3)

        val history = repository.observeHistory().first()
        assertEquals(listOf("第二本", "山海之间"), history.map { it.manga.title })
    }

    @Test
    fun `stats combine library completion and this week activity`() = runTest {
        libraryRepository.add(manga)
        repository.saveProgress(manga, chapter, pageIndex = 2, pageCount = 3)

        val stats = repository.observeStats().first()

        assertEquals(1, stats.libraryCount)
        assertEquals(1, stats.completedChapters)
        assertEquals(1, stats.chaptersThisWeek)
        assertEquals(1, stats.activeDaysThisWeek)
    }

    @Test
    fun `bulk mark completed records all chapters only once`() = runTest {
        val second = chapter.copy(id = "chapter-4", title = "第四话", number = "4")
        libraryRepository.add(manga)

        repository.markCompleted(manga, listOf(chapter, second))
        repository.markCompleted(manga, listOf(chapter))

        val states = repository.observeChapterStates("test", "manga-1").first()
        assertEquals(2, states.size)
        assertTrue(states.all { it.completed })
    }

    @Test
    fun `clear history removes progress but leaves library`() = runTest {
        libraryRepository.add(manga)
        repository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)

        repository.clearHistory()

        assertTrue(repository.observeHistory().first().isEmpty())
        assertNull(database.chapterProgressDao().find("test", "chapter-3"))
        assertEquals(1, database.libraryDao().observeCount().first())
    }

    @Test
    fun `remove history removes only that title`() = runTest {
        val other = manga.copy(id = "manga-2", title = "另一本")
        val otherChapter = chapter.copy(id = "chapter-2", mangaId = "manga-2")
        repository.saveProgress(manga, chapter, pageIndex = 0, pageCount = 3)
        repository.saveProgress(other, otherChapter, pageIndex = 0, pageCount = 3)

        repository.removeHistoryForManga("test", "manga-1")

        val history = repository.observeHistory().first()
        assertEquals(listOf("另一本"), history.map { it.manga.title })
        // Removing a history entry should not destroy chapter progress or read markers.
        assertTrue(database.chapterProgressDao().find("test", "chapter-3")!!.completed == false)
    }

    @Test
    fun `clear history and progress removes only that title`() = runTest {
        libraryRepository.add(manga)
        val other = manga.copy(id = "manga-2", title = "另一本")
        val otherChapter = chapter.copy(id = "chapter-2", mangaId = "manga-2")
        repository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)
        repository.saveProgress(other, otherChapter, pageIndex = 1, pageCount = 3)

        repository.clearHistoryAndProgressForManga("test", "manga-1")

        val history = repository.observeHistory().first()
        assertEquals(listOf("另一本"), history.map { it.manga.title })
        assertNull(database.chapterProgressDao().find("test", "chapter-3"))
        assertNull(repository.observeHistoryForManga("test", "manga-1").first())
        assertTrue(repository.observeChapterStates("test", "manga-1").first().isEmpty())
        assertEquals(0, repository.resumePage("test", "chapter-3"))
        assertTrue(database.chapterProgressDao().find("test", "chapter-2") != null)
        assertEquals(1, database.libraryDao().observeCount().first())
    }
}
