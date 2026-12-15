package com.baimiao.reader.ui.screens.history

import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class HistoryViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private lateinit var graph: TestGraph

    @Before
    fun setUp() {
        graph = TestGraph()
    }

    @After
    fun tearDown() {
        graph.close()
    }

    @Test
    fun `history view model exposes and clears read history`() = runBlocking {
        val manga = graph.source.mangaList.first()
        val chapter = graph.source.chapterList.first()
        graph.readingRepository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)
        val viewModel = graph.track(HistoryViewModel(graph.readingRepository, graph.time))

        val loaded = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.items.isNotEmpty() }
        }
        assertEquals(manga.title, loaded.items.single().manga.title)
        assertEquals(chapter.id, loaded.items.single().chapter.id)

        viewModel.clearHistory()
        val cleared = withTimeout(5_000) {
            viewModel.state.first { it.items.isEmpty() && !it.isLoading }
        }
        assertTrue(cleared.items.isEmpty())
    }

    @Test
    fun `removing a history item preserves chapter progress`() = runBlocking {
        val manga = graph.source.mangaList.first()
        val chapter = graph.source.chapterList.first()
        graph.readingRepository.saveProgress(manga, chapter, pageIndex = 2, pageCount = 3)
        val viewModel = graph.track(HistoryViewModel(graph.readingRepository, graph.time))
        val loaded = withTimeout(5_000) {
            viewModel.state.first { it.items.isNotEmpty() }
        }

        viewModel.removeItem(loaded.items.single())

        withTimeout(5_000) { viewModel.state.first { it.items.isEmpty() && !it.isLoading } }
        assertTrue(
            graph.database.chapterProgressDao()
                .find("fake", chapter.id)!!.completed,
        )
    }

    @Test
    fun `clearing history and progress for one manga keeps other titles`() = runBlocking {
        val first = graph.source.mangaList.first()
        val second = graph.source.mangaList.last()
        val firstChapter = graph.source.chapterList.first()
        val secondChapter = firstChapter.copy(id = "m2-c1", mangaId = second.id)
        graph.readingRepository.saveProgress(first, firstChapter, pageIndex = 1, pageCount = 3)
        graph.readingRepository.saveProgress(second, secondChapter, pageIndex = 1, pageCount = 3)
        val viewModel = graph.track(HistoryViewModel(graph.readingRepository, graph.time))
        val loaded = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.items.size == 2 }
        }
        val target = loaded.items.first { it.manga.id == first.id }

        viewModel.clearHistoryAndProgress(target)

        val after = withTimeout(5_000) { viewModel.state.first { it.items.size == 1 } }
        assertEquals(second.id, after.items.single().manga.id)
        assertNull(graph.database.chapterProgressDao().find(first.sourceId, firstChapter.id))
        assertNull(graph.database.historyDao().find(first.sourceId, first.id))
        assertNotNull(graph.database.chapterProgressDao().find(second.sourceId, secondChapter.id))
        assertNotNull(graph.database.historyDao().find(second.sourceId, second.id))
    }

    @Test
    fun `clearing history removes chapter progress as well`() = runBlocking {
        val manga = graph.source.mangaList.first()
        val chapter = graph.source.chapterList.first()
        graph.readingRepository.saveProgress(manga, chapter, pageIndex = 2, pageCount = 3)
        val viewModel = graph.track(HistoryViewModel(graph.readingRepository, graph.time))
        withTimeout(5_000) { viewModel.state.first { it.items.isNotEmpty() } }

        viewModel.clearHistory()

        withTimeout(5_000) { viewModel.state.first { it.items.isEmpty() && !it.isLoading } }
        assertNull(graph.database.chapterProgressDao().find("fake", chapter.id))
    }
}
