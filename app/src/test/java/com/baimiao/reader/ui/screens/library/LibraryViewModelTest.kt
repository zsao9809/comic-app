package com.baimiao.reader.ui.screens.library

import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class LibraryViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private lateinit var graph: TestGraph

    @Before
    fun setUp() = runBlocking {
        graph = TestGraph()
        graph.settingsRepository.setActiveSource(graph.source.id)
        graph.libraryRepository.add(graph.source.mangaList.first())
        graph.libraryRepository.add(graph.source.mangaList.last())
    }

    @After
    fun tearDown() {
        graph.close()
    }

    private fun createViewModel() = graph.track(LibraryViewModel(
        libraryRepository = graph.libraryRepository,
        catalogRepository = graph.catalogRepository,
    ))

    @Test
    fun `loads library and filters reading titles`() = runBlocking {
        val manga = graph.source.mangaList.first()
        val chapter = graph.source.chapterList.first()
        graph.readingRepository.saveProgress(manga, chapter, pageIndex = 0, pageCount = 3)
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isLoading && it.allItems.size == 2 } }

        viewModel.setFilter(LibraryFilter.READING)
        val filtered = viewModel.state.first()
        assertEquals(listOf(manga.title), filtered.items.map { it.manga.title })

        viewModel.setFilter(LibraryFilter.UNREAD)
        assertEquals(1, viewModel.state.first().items.size)
    }

    @Test
    fun `sorts by title and reports a healthy update check`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.allItems.size == 2 } }

        viewModel.setSort(LibrarySort.TITLE)
        val sorted = viewModel.state.first().items.map { it.manga.title }
        assertEquals(sorted.sorted(), sorted)

        viewModel.checkForUpdates()
        val checked = withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.notice != null }
        }
        assertEquals("书架已是最新", checked.notice)
        assertFalse(checked.isRefreshing)
    }

    @Test
    fun `removes a single title from the library while keeping reading progress`() = runBlocking {
        val manga = graph.source.mangaList.first()
        val chapter = graph.source.chapterList.first()
        graph.readingRepository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)
        val viewModel = createViewModel()
        val loaded = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.allItems.size == 2 }
        }
        val target = loaded.allItems.first { it.manga.id == manga.id }

        viewModel.remove(target)

        val after = withTimeout(5_000) {
            viewModel.state.first { it.allItems.size == 1 && it.notice != null }
        }
        assertFalse(graph.libraryRepository.isFollowed(manga.sourceId, manga.id))
        assertTrue(after.notice.orEmpty().contains(manga.title))
        assertNotNull(graph.database.chapterProgressDao().find(manga.sourceId, chapter.id))
    }

    @Test
    fun `removes multiple selected titles from the library`() = runBlocking {
        val viewModel = createViewModel()
        val loaded = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.allItems.size == 2 }
        }

        viewModel.removeItems(loaded.allItems)

        val after = withTimeout(5_000) {
            viewModel.state.first { it.allItems.isEmpty() && it.notice != null }
        }
        assertTrue(after.items.isEmpty())
        assertTrue(after.notice.orEmpty().contains("2"))
    }

    @Test
    fun `update failure is surfaced when every title fails`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.allItems.size == 2 } }
        graph.source.failure = SourceException.Network()

        viewModel.checkForUpdates()
        val failed = withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.error != null }
        }
        assertTrue(failed.error is SourceException.Network)
    }
}
