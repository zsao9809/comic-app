package com.baimiao.reader.ui.screens.reader

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.DownloadItem
import com.baimiao.reader.core.model.DownloadStatus
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.data.repository.DownloadReader
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakeComicSource
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.FakePreferencesStore
import com.baimiao.reader.ui.navigation.Destinations
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun tearDown() = runBlocking {
        viewModels.forEach { viewModel ->
            val scope = viewModel.viewModelScope
            val job = scope.coroutineContext[Job]
            scope.cancel()
            job?.join()
        }
        database.close()
    }

    private fun createViewModel(
        chapterId: String = "m1-c2",
        imagePrefetcher: ReaderImagePrefetcher = ReaderImagePrefetcher { },
        progressWriter: ReaderProgressWriter? = null,
    ): ReaderViewModel =
        createViewModel(
            handle = SavedStateHandle(
                mapOf(
                    Destinations.ARG_SOURCE_ID to "fake",
                    Destinations.ARG_MANGA_ID to "m1",
                    Destinations.ARG_CHAPTER_ID to chapterId,
                ),
            ),
            imagePrefetcher = imagePrefetcher,
            progressWriter = progressWriter,
        )

    private fun createViewModel(
        handle: SavedStateHandle,
        imagePrefetcher: ReaderImagePrefetcher = ReaderImagePrefetcher { },
        progressWriter: ReaderProgressWriter? = null,
    ): ReaderViewModel =
        ReaderViewModel(
            savedStateHandle = handle,
            catalogRepository = catalogRepository,
            readingRepository = readingRepository,
            downloadRepository = downloadReader,
            settingsRepository = settingsRepository,
            imagePrefetcher = imagePrefetcher,
            progressWriter = progressWriter,
        ).also { viewModels += it }

    private fun createViewModelWithSource(
        customSource: ComicSource,
        chapterId: String = "m1-c2",
    ): ReaderViewModel = ReaderViewModel(
        savedStateHandle = SavedStateHandle(
            mapOf(
                Destinations.ARG_SOURCE_ID to "fake",
                Destinations.ARG_MANGA_ID to "m1",
                Destinations.ARG_CHAPTER_ID to chapterId,
            ),
        ),
        catalogRepository = CatalogRepository(SourceRegistry(listOf(customSource))),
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
    fun `vertical next chapter preload prefetches first two page images`() = runBlocking {
        val prefetched = mutableListOf<List<String>>()
        val viewModel = createViewModel(
            imagePrefetcher = ReaderImagePrefetcher { prefetched += it },
        )
        withTimeout(10_000) {
            viewModel.state.first { it.pages.size == 3 && !it.isLoading }
        }
        assertEquals(ReaderMode.VERTICAL, viewModel.state.value.readerSettings.mode)

        viewModel.preloadNextChapter()
        val loaded = withTimeout(10_000) {
            viewModel.state.first { it.sections.size == 2 }
        }

        assertEquals(1, prefetched.size)
        assertEquals(
            loaded.sections.last().pages.take(2).map { it.imageUrl },
            prefetched.single(),
        )
    }

    @Test
    fun `paged next chapter preload does not trigger vertical image prefetch`() = runBlocking {
        settingsRepository.setReaderMode(ReaderMode.PAGED)
        val prefetched = mutableListOf<List<String>>()
        val viewModel = createViewModel(
            imagePrefetcher = ReaderImagePrefetcher { prefetched += it },
        )
        withTimeout(10_000) {
            viewModel.state.first {
                it.pages.isNotEmpty() &&
                    !it.isLoading &&
                    it.readerSettings.mode == ReaderMode.PAGED
            }
        }

        viewModel.preloadNextChapter()
        withTimeout(10_000) { viewModel.state.first { it.sections.size == 2 } }
        delay(50)

        assertTrue(prefetched.isEmpty())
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

    @Test
    fun `completed chapter reopens from first page`() = runBlocking {
        val manga = source.mangaList.first()
        val chapter = source.chapterList.first { it.id == "m1-c2" }
        readingRepository.saveProgress(manga, chapter, pageIndex = 2, pageCount = 3)

        val viewModel = createViewModel()
        val state = withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading }
        }

        assertEquals("m1-c2", state.currentChapter?.id)
        assertEquals(0, state.currentPage)
        assertEquals(0, state.currentItemIndex)
    }

    @Test
    fun `catalog chapter failure is exposed and retry loads full chapter list`() = runBlocking {
        val controllable = ControllableSource(source)
        controllable.failChapters = SourceException.Network()
        val viewModel = createViewModelWithSource(controllable)
        val failed = withTimeout(10_000) {
            viewModel.state.first {
                it.pages.isNotEmpty() && !it.isLoading && it.catalogFailed && !it.isCatalogLoading
            }
        }
        assertEquals("m1-c2", failed.currentChapter?.id)
        assertEquals(1, failed.chapters.size)
        assertFalse(failed.hasNextChapter)

        controllable.failChapters = null
        viewModel.retryCatalog()
        val recovered = withTimeout(10_000) {
            viewModel.state.first {
                !it.catalogFailed && !it.isCatalogLoading && it.chapters.size == 4
            }
        }
        assertEquals("m1-c2", recovered.currentChapter?.id)
        assertEquals(1, recovered.chapterIndex)
        assertEquals("m1-c3", recovered.nextChapter?.id)
    }

    @Test
    fun `initial pages are exposed before slow chapter catalog finishes`() = runBlocking {
        val controllable = ControllableSource(source)
        val gate = CompletableDeferred<Unit>()
        controllable.chaptersGate = gate
        val viewModel = createViewModelWithSource(controllable)
        val initial = withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading }
        }
        assertEquals("m1-c2", initial.currentChapter?.id)
        assertEquals(3, initial.pages.size)
        assertEquals(1, initial.chapters.size)

        gate.complete(Unit)
        val enriched = withTimeout(10_000) {
            viewModel.state.first { it.chapters.size == 4 && !it.catalogFailed && !it.isCatalogLoading }
        }
        assertEquals("m1-c3", enriched.nextChapter?.id)
        assertEquals("m1-c2", enriched.currentChapter?.id)
    }

    @Test
    fun `offline local open records catalog failure and local only state`() = runBlocking {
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
        source.failure = SourceException.Network()

        val viewModel = createViewModel()
        val state = withTimeout(10_000) {
            viewModel.state.first {
                it.pages.isNotEmpty() &&
                    it.isLocal &&
                    it.isLocalOnly &&
                    it.catalogFailed &&
                    !it.isCatalogLoading
            }
        }
        assertTrue(state.isLocalOnly)
        assertEquals(1, state.chapters.size)
        assertEquals("m1-c2", state.currentChapter?.id)
        assertFalse(state.hasNextChapter)

        source.failure = null
        viewModel.retryCatalog()
        val recovered = withTimeout(10_000) {
            viewModel.state.first { !it.catalogFailed && !it.isLocalOnly && it.chapters.size == 4 }
        }
        assertTrue(recovered.isLocal)
        assertEquals("m1-c2", recovered.currentChapter?.id)
    }

    @Test
    fun `page refresh failure retries current page instead of next chapter`() = runBlocking {
        val viewModel = createViewModel()
        val initial = withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading && it.chapters.size == 4 }
        }
        val version = initial.pageRefreshVersion
        source.failure = SourceException.Network()
        viewModel.refreshPages()
        val failed = withTimeout(10_000) {
            viewModel.state.first {
                it.errorContext == ReaderErrorContext.PAGE_REFRESH && !it.isRefreshingPages
            }
        }
        assertEquals("m1-c2", failed.currentChapter?.id)
        assertEquals(version, failed.pageRefreshVersion)
        assertTrue(failed.sections.none { it.chapter.id == "m1-c3" })

        source.failure = null
        viewModel.retry()
        val recovered = withTimeout(10_000) {
            viewModel.state.first { it.error == null && it.pageRefreshVersion == version + 1 }
        }
        assertEquals("m1-c2", recovered.currentChapter?.id)
        assertEquals(initial.pages.map { it.imageUrl }, recovered.pages.map { it.imageUrl })
    }

    @Test
    fun `page refresh exposes refreshing state and advances reload version with same URLs`() = runBlocking {
        val controllable = ControllableSource(source)
        val viewModel = createViewModelWithSource(controllable)
        val initial = withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading && it.chapters.size == 4 }
        }
        val gate = CompletableDeferred<Unit>()
        controllable.pagesGate = gate
        viewModel.refreshPages()
        val refreshing = withTimeout(10_000) {
            viewModel.state.first { it.isRefreshingPages }
        }
        assertEquals(initial.pageRefreshVersion, refreshing.pageRefreshVersion)

        gate.complete(Unit)
        val refreshed = withTimeout(10_000) {
            viewModel.state.first {
                !it.isRefreshingPages && it.pageRefreshVersion == initial.pageRefreshVersion + 1
            }
        }
        assertEquals(initial.pages.map { it.imageUrl }, refreshed.pages.map { it.imageUrl })
        assertEquals("m1-c2", refreshed.currentChapter?.id)
    }

    @Test
    fun `page retry targets failed adjacent chapter and keeps current position`() = runBlocking {
        val controllable = ControllableSource(source)
        val viewModel = createViewModelWithSource(controllable)
        val initial = withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading && it.chapters.size == 4 }
        }
        viewModel.onPageChanged(1)
        withTimeout(10_000) { viewModel.state.first { it.currentPage == 1 } }
        viewModel.preloadNextChapter()
        val withNext = withTimeout(10_000) { viewModel.state.first { it.sections.size == 2 } }
        val c2Before = withNext.sections.first { it.chapter.id == "m1-c2" }.pages.map { it.imageUrl }
        val c3Before = withNext.sections.first { it.chapter.id == "m1-c3" }.pages.map { it.imageUrl }
        val version = withNext.pageRefreshVersion
        val itemIndex = withNext.currentItemIndex
        controllable.pageRequests.clear()
        controllable.pagesRewrite = { chapterId, pages ->
            if (chapterId == "m1-c3") {
                pages.map { it.copy(imageUrl = it.imageUrl + "?retry=1") }
            } else {
                pages
            }
        }

        viewModel.refreshPages("m1-c3", 1)

        val refreshed = withTimeout(10_000) {
            viewModel.state.first {
                it.pageRefreshVersion == version + 1 && !it.isRefreshingPages
            }
        }
        assertEquals(listOf("m1-c3"), controllable.pageRequests)
        assertEquals("m1-c2", refreshed.currentChapter?.id)
        assertEquals(itemIndex, refreshed.currentItemIndex)
        assertEquals(1, refreshed.currentPage)
        assertEquals(
            c2Before,
            refreshed.sections.first { it.chapter.id == "m1-c2" }.pages.map { it.imageUrl },
        )
        val c3Pages = refreshed.sections.first { it.chapter.id == "m1-c3" }.pages.map { it.imageUrl }
        assertTrue(c3Pages.isNotEmpty())
        assertTrue(c3Pages.all { it.endsWith("?retry=1") })
        assertTrue(c3Pages != c3Before)
        assertEquals(initial.chapters.size, refreshed.chapters.size)
    }

    @Test
    fun `failed adjacent page retry retries the same chapter`() = runBlocking {
        val controllable = ControllableSource(source)
        val viewModel = createViewModelWithSource(controllable)
        withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading && it.chapters.size == 4 }
        }
        viewModel.preloadNextChapter()
        val withNext = withTimeout(10_000) { viewModel.state.first { it.sections.size == 2 } }
        val version = withNext.pageRefreshVersion
        controllable.pageRequests.clear()
        controllable.failPages = SourceException.Network()

        viewModel.refreshPages("m1-c3", 2)
        val failed = withTimeout(10_000) {
            viewModel.state.first {
                it.errorContext == ReaderErrorContext.PAGE_REFRESH && !it.isRefreshingPages
            }
        }
        assertEquals("m1-c2", failed.currentChapter?.id)
        assertEquals(listOf("m1-c3"), controllable.pageRequests)

        controllable.failPages = null
        controllable.pageRequests.clear()
        controllable.pagesRewrite = { chapterId, pages ->
            if (chapterId == "m1-c3") {
                pages.map { it.copy(imageUrl = it.imageUrl + "?retry=1") }
            } else {
                pages
            }
        }
        viewModel.retry()
        val recovered = withTimeout(10_000) {
            viewModel.state.first { it.error == null && it.pageRefreshVersion == version + 1 }
        }
        assertEquals(listOf("m1-c3"), controllable.pageRequests)
        assertEquals("m1-c2", recovered.currentChapter?.id)
        assertTrue(
            recovered.sections.first { it.chapter.id == "m1-c3" }.pages
                .all { it.imageUrl.endsWith("?retry=1") },
        )
    }

    @Test
    fun `page retry reloads local chapter section without network`() = runBlocking {
        val chapter = source.chapterList.first { it.id == "m1-c3" }
        downloadReader.local = mapOf(
            chapter.id to listOf(
                ComicPage(0, "file:///old-1.jpg"),
                ComicPage(1, "file:///old-2.jpg"),
                ComicPage(2, "file:///old-3.jpg"),
            ),
        )
        val controllable = ControllableSource(source)
        val viewModel = createViewModelWithSource(controllable)
        withTimeout(10_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading && it.chapters.size == 4 }
        }
        viewModel.preloadNextChapter()
        val withNext = withTimeout(10_000) { viewModel.state.first { it.sections.size == 2 } }
        assertTrue(withNext.sections.first { it.chapter.id == "m1-c3" }.isLocal)
        val version = withNext.pageRefreshVersion
        controllable.pageRequests.clear()
        downloadReader.local = mapOf(
            chapter.id to listOf(
                ComicPage(0, "file:///new-1.jpg"),
                ComicPage(1, "file:///new-2.jpg"),
                ComicPage(2, "file:///new-3.jpg"),
            ),
        )

        viewModel.refreshPages("m1-c3", 1)

        val refreshed = withTimeout(10_000) {
            viewModel.state.first { it.pageRefreshVersion == version + 1 && !it.isRefreshingPages }
        }
        assertTrue(controllable.pageRequests.isEmpty())
        val c3 = refreshed.sections.first { it.chapter.id == "m1-c3" }
        assertTrue(c3.isLocal)
        assertTrue(c3.pages.all { it.imageUrl.contains("/new-") })
        assertEquals("m1-c2", refreshed.currentChapter?.id)
    }

    @Test
    fun `vertical scroll offset is restored on chapter return and process recreation`() = runBlocking {
        val handle = SavedStateHandle(
            mapOf(
                Destinations.ARG_SOURCE_ID to "fake",
                Destinations.ARG_MANGA_ID to "m1",
                Destinations.ARG_CHAPTER_ID to "m1-c2",
            ),
        )
        val viewModel = createViewModel(handle)
        withTimeout(10_000) {
            viewModel.state.first { it.entries.isNotEmpty() && !it.isLoading }
        }
        viewModel.onPageChanged(1)
        val pageOneIndex = withTimeout(10_000) {
            viewModel.state.first { it.currentPage == 1 }.entries.indexOfFirst { entry ->
                entry is ReaderEntry.Page &&
                    entry.chapter.id == "m1-c2" &&
                    entry.pageIndex == 1
            }
        }
        withTimeout(10_000) {
            while (database.chapterProgressDao().find("fake", "m1-c2")?.pageIndex != 1) {
                delay(20)
            }
        }
        assertEquals(1, pageOneIndex)
        viewModel.onVerticalScrollPositionChanged(pageOneIndex, 180)

        viewModel.nextChapter()
        withTimeout(10_000) {
            viewModel.state.first {
                it.currentChapter?.id == "m1-c3" && it.pages.isNotEmpty() && !it.isChapterLoading
            }
        }
        viewModel.openChapter("m1-c2")
        val reopened = withTimeout(10_000) {
            viewModel.state.first {
                it.currentChapter?.id == "m1-c2" &&
                    it.pages.isNotEmpty() &&
                    !it.isChapterLoading &&
                    !it.isLoading
            }
        }
        assertEquals("page:m1-c2:1", reopened.restoreScrollKey)
        assertEquals(180, reopened.restoreScrollOffset)

        val restored = createViewModel(handle)
        val state = withTimeout(10_000) {
            restored.state.first {
                it.currentChapter?.id == "m1-c2" && it.pages.isNotEmpty() && !it.isLoading
            }
        }
        assertEquals("page:m1-c2:1", state.restoreScrollKey)
        assertEquals(180, state.restoreScrollOffset)
    }

    @Test
    fun `reader display settings update state and persist`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(10_000) { viewModel.state.first { it.pages.isNotEmpty() } }

        viewModel.setBrightness(0.4f)
        withTimeout(5_000) {
            viewModel.state.first { it.readerSettings.brightness == 0.4f }
        }
        viewModel.setKeepScreenOn(false)
        withTimeout(5_000) {
            viewModel.state.first { !it.readerSettings.keepScreenOn }
        }
        viewModel.setPageGap(16)
        withTimeout(5_000) {
            viewModel.state.first { it.readerSettings.pageGap == 16 }
        }
        viewModel.setShowPageNumber(false)
        withTimeout(5_000) {
            viewModel.state.first { !it.readerSettings.showPageNumber }
        }
        viewModel.setDataSaver(true)
        withTimeout(5_000) {
            viewModel.state.first { it.readerSettings.dataSaver }
        }

        val persisted = settingsRepository.current().reader
        assertEquals(0.4f, persisted.brightness, 0.0001f)
        assertFalse(persisted.keepScreenOn)
        assertEquals(16, persisted.pageGap)
        assertFalse(persisted.showPageNumber)
        assertTrue(persisted.dataSaver)
    }

    @Test
    fun `progress persists after viewModelScope cancellation through injected writer scope`() = runBlocking {
        val dispatcher = QueuedDispatcher()
        val writerScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val viewModel = createViewModel(
                progressWriter = ReaderProgressWriter(
                    scope = writerScope,
                    readingRepository = readingRepository,
                ),
            )
            withTimeout(10_000) {
                viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading }
            }

            viewModel.onPageChanged(2)

            val scope = viewModel.viewModelScope
            val scopeJob = scope.coroutineContext[Job]
            scope.cancel()
            scopeJob?.join()

            // The queued write only runs after the ViewModel scope has been canceled.
            dispatcher.release()

            withTimeout(10_000) {
                while (true) {
                    val current = database.chapterProgressDao().find("fake", "m1-c2")
                    if (current?.completed == true && current.pageIndex == 2) break
                    delay(20)
                }
            }
            val progress = database.chapterProgressDao().find("fake", "m1-c2")!!
            assertTrue(progress.completed)
            assertEquals(2, progress.pageIndex)

            // Calls after viewModelScope cancellation still submit through the external writer.
            viewModel.onPageChanged(1)
            withTimeout(10_000) {
                var savedPage = database.chapterProgressDao().find("fake", "m1-c2")?.pageIndex
                while (savedPage != 1) {
                    delay(20)
                    savedPage = database.chapterProgressDao().find("fake", "m1-c2")?.pageIndex
                }
            }
            val reread = database.chapterProgressDao().find("fake", "m1-c2")!!
            assertTrue(reread.completed)
            assertEquals(1, reread.pageIndex)
        } finally {
            writerScope.cancel()
        }
    }

    @Test
    fun `rapid page changes persist the latest page despite reordered writer dispatch`() = runBlocking {
        val dispatcher = QueuedDispatcher()
        val writerScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val viewModel = createViewModel(
                progressWriter = ReaderProgressWriter(
                    scope = writerScope,
                    readingRepository = readingRepository,
                ),
            )
            withTimeout(10_000) {
                viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading }
            }

            viewModel.onPageChanged(0)
            viewModel.onPageChanged(1)
            viewModel.onPageChanged(2)

            // Running the queued coroutine starts in reverse order still persists FIFO and skips
            // snapshots whose page was superseded before their turn.
            dispatcher.release(reverse = true)

            withTimeout(10_000) {
                while (true) {
                    val current = database.chapterProgressDao().find("fake", "m1-c2")
                    if (current?.completed == true && current.pageIndex == 2) break
                    delay(20)
                }
            }
            val progress = database.chapterProgressDao().find("fake", "m1-c2")!!
            assertTrue(progress.completed)
            assertEquals(2, progress.pageIndex)
        } finally {
            writerScope.cancel()
        }
    }

    @Test
    fun `progress writer skips stale snapshots and persists snapshots in FIFO order`() = runBlocking {
        val dispatcher = QueuedDispatcher()
        val writerScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val writer = ReaderProgressWriter(
                scope = writerScope,
                readingRepository = readingRepository,
            )
            val manga = source.mangaList.first()
            val chapterOne = source.chapterList.first { it.id == "m1-c1" }
            val chapterTwo = source.chapterList.first { it.id == "m1-c2" }
            writer.submit(
                snapshot = ReaderProgressSnapshot(
                    manga = manga,
                    chapter = chapterOne,
                    pageIndex = 2,
                    pageCount = 3,
                ),
                isStillCurrent = { false },
            )
            writer.submit(
                snapshot = ReaderProgressSnapshot(
                    manga = manga,
                    chapter = chapterTwo,
                    pageIndex = 0,
                    pageCount = 3,
                ),
            )
            writer.submit(
                snapshot = ReaderProgressSnapshot(
                    manga = manga,
                    chapter = chapterTwo,
                    pageIndex = 2,
                    pageCount = 3,
                ),
            )

            dispatcher.release(reverse = true)

            withTimeout(10_000) {
                while (true) {
                    val current = database.chapterProgressDao().find("fake", "m1-c2")
                    if (current?.completed == true && current.pageIndex == 2) break
                    delay(20)
                }
            }
            assertNull(database.chapterProgressDao().find("fake", "m1-c1"))
            val saved = database.chapterProgressDao().find("fake", "m1-c2")!!
            assertEquals(2, saved.pageIndex)
            assertTrue(saved.completed)
        } finally {
            writerScope.cancel()
        }
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()
        private var released = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            val runNow = synchronized(this) {
                if (released) {
                    true
                } else {
                    tasks.addLast(block)
                    false
                }
            }
            if (runNow) block.run()
        }

        fun release(reverse: Boolean = false) {
            val pending = synchronized(this) {
                released = true
                val queued = if (reverse) tasks.toList().asReversed() else tasks.toList()
                tasks.clear()
                queued
            }
            pending.forEach { it.run() }
        }
    }

    private class ControllableSource(
        private val delegate: FakeComicSource,
    ) : ComicSource by delegate {
        @Volatile
        var failChapters: SourceException? = null

        @Volatile
        var failPages: SourceException? = null

        @Volatile
        var chaptersGate: CompletableDeferred<Unit>? = null

        @Volatile
        var pagesGate: CompletableDeferred<Unit>? = null

        @Volatile
        var pagesRewrite: ((String, List<ComicPage>) -> List<ComicPage>)? = null

        val pageRequests = mutableListOf<String>()

        override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage {
            chaptersGate?.await()
            failChapters?.let { throw it }
            return delegate.chapters(mangaId, offset, limit)
        }

        override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> {
            pagesGate?.await()
            pageRequests += chapterId
            failPages?.let { throw it }
            val pages = delegate.pages(chapterId, dataSaver)
            return pagesRewrite?.invoke(chapterId, pages) ?: pages
        }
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
