package com.baimiao.reader.ui.screens.home

import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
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
class HomeViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    private lateinit var graph: TestGraph

    @Before
    fun setUp() = runBlocking {
        graph = TestGraph()
        graph.settingsRepository.setActiveSource(graph.source.id)
        graph.settingsRepository.setOnboardingComplete(true)
    }

    @After
    fun tearDown() {
        graph.close()
    }

    private fun createViewModel() = graph.track(HomeViewModel(
        catalogRepository = graph.catalogRepository,
        libraryRepository = graph.libraryRepository,
        readingRepository = graph.readingRepository,
        settingsRepository = graph.settingsRepository,
    ))

    @Test
    fun `loads latest and popular sections in background`() = runBlocking {
        graph.source.popularCalls = 0
        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.sections.isNotEmpty() }
        }

        assertEquals(2, state.sections.size)
        assertEquals(listOf("latest", "popular"), state.sections.map { it.id })
        assertTrue(graph.source.popularCalls >= 1)
        assertTrue(graph.source.latestCalls >= 1)
        assertNotNull(state.featured)
    }

    @Test
    fun `emits network error without losing the loading contract`() = runBlocking {
        graph.source.failure = SourceException.Network()
        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.error != null }
        }

        assertTrue(state.sections.isEmpty())
        assertTrue(state.error is SourceException.Network)
    }

    @Test
    fun `refresh recovers after a transient error`() = runBlocking {
        graph.source.failure = SourceException.Network()
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.error != null } }

        graph.source.failure = null
        viewModel.refresh()
        val recovered = withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.error == null && it.sections.isNotEmpty() }
        }
        assertEquals(2, recovered.sections.size)
    }

    @Test
    fun `continue reading reflects persisted history`() = runBlocking {
        val manga = graph.source.mangaList.first()
        val chapter = graph.source.chapterList.first()
        graph.readingRepository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)
        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { it.continueReading != null && it.sections.isNotEmpty() }
        }

        assertEquals(manga.title, state.continueReading?.manga?.title)
        assertEquals(chapter.id, state.continueReading?.chapter?.id)
    }

    @Test
    fun `featured title is not repeated in catalog sections`() = runBlocking {
        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.sections.isNotEmpty() }
        }

        val featured = state.featured
        assertNotNull(featured)
        assertTrue(
            state.sections.all { section ->
                section.items.none { it.key == featured!!.key }
            },
        )
    }

    @Test
    fun `library updates drive the follow rail`() = runBlocking {
        graph.libraryRepository.add(graph.source.mangaList.first())
        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { it.updates.isNotEmpty() && !it.isLoading }
        }

        assertEquals(1, state.updates.size)
        assertEquals("山月记", state.updates.single().manga.title)
    }
}
