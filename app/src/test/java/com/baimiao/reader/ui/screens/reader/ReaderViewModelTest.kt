package com.baimiao.reader.ui.screens.reader

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.data.repository.DownloadReader
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakeComicSource
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.FakePreferencesStore
import com.baimiao.reader.ui.navigation.Destinations
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.Timeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(90)

    private lateinit var context: Context
    private lateinit var database: BaimiaoDatabase
    private lateinit var source: FakeComicSource
    private lateinit var catalogRepository: CatalogRepository
    private lateinit var readingRepository: ReadingRepository
    private lateinit var downloadReader: FakeDownloadReader
    private lateinit var settingsRepository: SettingsRepository
    private val now = 1_766_000_000_000L
    private val viewModels = mutableListOf<ReaderViewModel>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = androidx.room.Room.inMemoryDatabaseBuilder(context, BaimiaoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        source = FakeComicSource()
        catalogRepository = CatalogRepository(SourceRegistry(listOf(source)))
        readingRepository = ReadingRepository(
            database = database,
            time = TimeProvider { now },
        )
        settingsRepository = SettingsRepository(FakePreferencesStore())
        downloadReader = FakeDownloadReader()
    }

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        database.close()
    }

    private fun createViewModel(chapterId: String = "m1-c2"): ReaderViewModel =
        createViewModel(
            SavedStateHandle(
                mapOf(
                    Destinations.ARG_SOURCE_ID to "fake",
                    Destinations.ARG_MANGA_ID to "m1",
                    Destinations.ARG_CHAPTER_ID to chapterId,
                ),
            ),
        )

    private fun createViewModel(handle: SavedStateHandle): ReaderViewModel =
        ReaderViewModel(
            savedStateHandle = handle,
            catalogRepository = catalogRepository,
            readingRepository = readingRepository,
            downloadRepository = downloadReader,
            settingsRepository = settingsRepository,
        ).also { viewModels += it }

    @Test
    fun `opens current chapter and restores exact page`() = runBlocking {
        val manga = source.mangaList.first()
        val chapter = source.chapterList.first { it.id == "m1-c2" }
        readingRepository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)

        val viewModel = createViewModel()
        val state = withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading }
        }

        assertEquals("m1-c2", state.currentChapter?.id)
        assertEquals(1, state.currentPage)
        assertEquals(3, state.pages.size)
        assertEquals(1, state.chapterIndex)
        assertFalse(state.isLocal)
    }

    @Test
    fun `page changes persist completion and dedupe writes`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(10_000) { viewModel.state.first { it.pages.isNotEmpty() } }

        viewModel.onPageChanged(2)
        withTimeout(10_000) {
            var progress: com.baimiao.reader.data.local.ChapterProgressEntity? = null
            while (progress?.completed != true) {
                progress = database.chapterProgressDao().find("fake", "m1-c2")
                delay(20)
            }
        }
        viewModel.onPageChanged(2)
        val progress = database.chapterProgressDao().find("fake", "m1-c2")!!
        assertTrue(progress.completed)
        assertEquals(2, progress.pageIndex)
    }

    @Test
    fun `next and previous chapter navigation works`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(10_000) { viewModel.state.first { it.pages.isNotEmpty() } }

        viewModel.nextChapter()
        val next = withTimeout(10_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c3" && it.pages.isNotEmpty() }
        }
        assertEquals(2, next.chapterIndex)

        viewModel.previousChapter()
        val previous = withTimeout(10_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c2" && it.pages.isNotEmpty() }
        }
        assertEquals(1, previous.chapterIndex)
    }

    @Test
    fun `failed chapter switch can be retried after network recovers`() = runBlocking {
        val viewModel = createViewModel()
        val initial = withTimeoutOrNull(45_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isChapterLoading }
        } ?: error("initial reader state: ${viewModel.state.value}")
        assertEquals("m1-c2", initial.currentChapter?.id)
        assertEquals("m1-c3", initial.nextChapter?.id)

        source.failPagesOnce = com.baimiao.reader.core.model.SourceException.Network()

        viewModel.nextChapter()
        val failed = withTimeoutOrNull(45_000) {
            viewModel.state.first { it.error != null && it.currentChapter?.id == "m1-c2" }
        } ?: error("failed switch state: ${viewModel.state.value}")
        assertTrue(failed.error != null)
        // Let the failed request finish unwinding before simulating the user's retry tap.
        delay(250)

        viewModel.retry()
        val recovered = withTimeoutOrNull(45_000) {
            viewModel.state.first {
                it.currentChapter?.id == "m1-c3" && it.error == null && it.pages.isNotEmpty()
            }
        } ?: error("recovered reader state: ${viewModel.state.value}")
        assertEquals("m1-c3", recovered.currentChapter?.id)
    }

    @Test
    fun `process recreation restores the chapter the user navigated to`() = runBlocking {
        val handle = SavedStateHandle(
            mapOf(
                Destinations.ARG_SOURCE_ID to "fake",
                Destinations.ARG_MANGA_ID to "m1",
                Destinations.ARG_CHAPTER_ID to "m1-c2",
            ),
        )
        val first = createViewModel(handle)
        withTimeout(10_000) { first.state.first { it.pages.isNotEmpty() } }
        first.nextChapter()
        withTimeout(10_000) {
            first.state.first { it.currentChapter?.id == "m1-c3" && it.pages.isNotEmpty() }
        }

        val restored = createViewModel(handle)
        val state = withTimeout(10_000) {
            restored.state.first { it.pages.isNotEmpty() && !it.isLoading }
        }

        assertEquals("m1-c3", state.currentChapter?.id)
    }

    @Test
    fun `preloads following chapters and trims old sections`() = runBlocking {
        val viewModel = createViewModel(chapterId = "m1-c1")
        withTimeout(10_000) {
            viewModel.state.first { it.entries.isNotEmpty() && !it.isLoading }
        }

        viewModel.preloadNextChapter()
        val second = withTimeout(10_000) {
            viewModel.state.first { it.sections.size == 2 }
        }
        assertEquals("m1-c1", second.currentChapter?.id)
        assertTrue(second.entries[3] is ReaderEntry.Divider)
        assertEquals("m1-c2", second.entries[3].chapter.id)

        viewModel.onItemChanged(4)
        val inSecond = withTimeout(10_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c2" && it.currentPage == 0 }
        }
        assertEquals("m1-c2", inSecond.currentChapter?.id)
        withTimeout(10_000) {
            while (database.chapterProgressDao().find("fake", "m1-c2") == null) delay(20)
        }

        viewModel.preloadNextChapter()
        val third = withTimeout(10_000) {
            viewModel.state.first { it.sections.size == 3 }
        }
        viewModel.onItemChanged(third.entries.indexOfFirst { entry ->
            entry is ReaderEntry.Page &&
                entry.chapter.id == "m1-c3" &&
                entry.pageIndex == 0
        })
        withTimeout(10_000) { viewModel.state.first { it.currentChapter?.id == "m1-c3" } }

        viewModel.preloadNextChapter()
        val trimmed = withTimeout(10_000) {
            viewModel.state.first {
                it.sections.size == 3 &&
                    it.sections.first().chapter.id == "m1-c2" &&
                    it.currentChapter?.id == "m1-c3"
            }
        }
        assertEquals("m1-c3", trimmed.currentChapter?.id)
        assertEquals(4, trimmed.currentItemIndex)
        assertEquals("m1-c2", trimmed.sections.first().chapter.id)
    }

    @Test
    fun `preloads previous chapter and keeps reading position`() = runBlocking {
        val viewModel = createViewModel(chapterId = "m1-c3")
        withTimeout(10_000) {
            viewModel.state.first { it.entries.isNotEmpty() && !it.isLoading }
        }

        viewModel.preloadPreviousChapter()
        val withPrevious = withTimeout(10_000) {
            viewModel.state.first { it.sections.size == 2 }
        }
        assertEquals("m1-c3", withPrevious.currentChapter?.id)
        assertEquals(4, withPrevious.currentItemIndex)
        assertTrue(withPrevious.entries[0] is ReaderEntry.Page)
        assertEquals("m1-c2", withPrevious.entries[0].chapter.id)
        assertTrue(withPrevious.entries[3] is ReaderEntry.Divider)
        assertEquals("m1-c3", withPrevious.entries[3].chapter.id)

        viewModel.onItemChanged(1)
        val inPrevious = withTimeout(10_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c2" && it.currentPage == 1 }
        }
        assertEquals("m1-c2", inPrevious.currentChapter?.id)
    }

    @Test
    fun `position events survive index shifts after prepending`() = runBlocking {
        val viewModel = createViewModel(chapterId = "m1-c2")
        withTimeout(10_000) {
            viewModel.state.first { it.entries.isNotEmpty() && !it.isLoading }
        }
        viewModel.onItemChanged(0)
        withTimeout(10_000) { viewModel.state.first { it.currentPage == 0 } }

        viewModel.preloadPreviousChapter()
        withTimeout(10_000) { viewModel.state.first { it.sections.size == 2 } }

        viewModel.onItemChanged(0)
        val state = withTimeout(10_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c1" }
        }
        assertEquals("m1-c1", state.currentChapter?.id)
        assertEquals(0, state.currentPage)
    }

    @Test
    fun `downloaded chapter is preferred and marked local`() = runBlocking {
        val chapter = source.chapterList.first { it.id == "m1-c2" }
        downloadReader.local = mutableMapOf(
            chapter.id to listOf(
                ComicPage(0, "file:///page-1.jpg"),
                ComicPage(1, "file:///page-2.jpg"),
                ComicPage(2, "file:///page-3.jpg"),
            ),
        )
        downloadReader.items = listOf(
            DownloadItem(
                sourceId = "fake",
                mangaId = "m1",
                mangaTitle = "山月记",
                chapterId = chapter.id,
                chapterTitle = chapter.title,
                chapterNumber = chapter.number,
                coverUrl = null,
                pageCount = 3,
                downloadedPages = 3,
                bytes = 9,
                state = DownloadStatus.COMPLETED,
                error = null,
                createdAt = now,
                updatedAt = now,
            ),
        )

        val viewModel = createViewModel()
        val state = withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && it.isLocal }
        }

        assertTrue(state.isLocal)
        assertEquals(3, state.pages.size)
        assertTrue(state.pages.all { it.imageUrl.startsWith("file:") })
    }

    private class FakeDownloadReader : DownloadReader {
        var local: Map<String, List<ComicPage>> = emptyMap()
        var items: List<DownloadItem> = emptyList()

        override suspend fun localPages(sourceId: String, chapterId: String): List<ComicPage> =
            local[chapterId].orEmpty()

        override suspend fun findDownload(sourceId: String, chapterId: String): DownloadItem? =
            items.firstOrNull { it.chapterId == chapterId }

        override suspend fun downloadsForManga(sourceId: String, mangaId: String): List<DownloadItem> =
            items.filter { it.sourceId == sourceId && it.mangaId == mangaId }
    }
}
