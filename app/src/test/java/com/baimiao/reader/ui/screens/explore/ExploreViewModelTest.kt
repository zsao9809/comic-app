package com.baimiao.reader.ui.screens.explore

import androidx.lifecycle.SavedStateHandle
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import com.baimiao.reader.ui.navigation.Destinations
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class ExploreViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    private lateinit var graph: TestGraph

    @Before
    fun setUp() = runBlocking {
        graph = TestGraph()
        graph.settingsRepository.setActiveSource(graph.source.id)
    }

    @After
    fun tearDown() {
        graph.close()
    }

    private fun createViewModel(
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
    ) = graph.track(ExploreViewModel(
        catalogRepository = graph.catalogRepository,
        settingsRepository = graph.settingsRepository,
        searchHistoryRepository = graph.searchHistoryRepository,
        savedStateHandle = savedStateHandle,
    ))

    @Test
    fun `loads discovery content and tags`() = runBlocking {
        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isInitialLoading && it.popular.isNotEmpty() }
        }

        assertEquals(2, state.popular.size)
        assertEquals(listOf("奇幻", "悬疑"), state.tags.map { it.name })
    }

    @Test
    fun `submitting a query renders results and records history`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }

        viewModel.submitQuery("山月")

        val state = withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching && it.results.isNotEmpty() }
        }
        assertEquals(listOf("山月记"), state.results.map { it.title })
        assertEquals("山月", state.activeQuery)
        assertTrue(graph.source.searchCalls > 0)
        val history = withTimeout(5_000) {
            graph.searchHistoryRepository.observeRecent().first { it.isNotEmpty() }
        }
        assertEquals(listOf("山月"), history)
    }

    @Test
    fun `blank submit returns to discovery instead of searching all`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }
        viewModel.submitQuery("山月")
        withTimeout(5_000) { viewModel.state.first { it.hasSearched } }
        withTimeout(5_000) {
            graph.searchHistoryRepository.observeRecent().first { it.isNotEmpty() }
        }

        viewModel.submitQuery("")

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.hasSearched }
        }
        assertEquals("", state.query)
        assertTrue(state.results.isEmpty())
    }

    @Test
    fun `quick tag triggers a filtered search with AND semantics`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.tags.isNotEmpty() } }

        viewModel.toggleQuickTag(graph.source.tags().first { it.id == "fantasy" })

        val state = withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching }
        }
        assertEquals(setOf("fantasy"), state.filters.tagIds)
        assertEquals(setOf("fantasy"), graph.source.lastSearchFilters?.tagIds)
        assertNotNull(graph.source.lastSearchFilters)
    }

    @Test
    fun `filters can be applied with a blank query`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }

        viewModel.applyFilters(SearchFilters(tagIds = setOf("mystery")))

        val state = withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching }
        }
        assertTrue(state.hasSearched)
        assertEquals(setOf("mystery"), state.filters.tagIds)
    }

    @Test
    fun `saved author query runs once with the full author string`() = runBlocking {
        val savedStateHandle = SavedStateHandle(
            mapOf(Destinations.ARG_AUTHOR_QUERY to "A / B"),
        )
        val viewModel = createViewModel(savedStateHandle)

        val state = withTimeout(5_000) {
            viewModel.state.first {
                it.hasSearched && !it.isSearching && it.activeQuery == "A / B"
            }
        }

        assertEquals("A / B", state.activeQuery)
        assertEquals("A / B", state.query)
        assertTrue(state.filters.tagIds.isEmpty())
        assertTrue(state.filters.statuses.isEmpty())
        assertEquals(MangaSort.RELEVANCE, state.filters.sort)
        assertEquals("A / B", graph.source.lastSearchFilters?.query)
        assertEquals(MangaSort.RELEVANCE, graph.source.lastSearchFilters?.sort)
        assertTrue(graph.source.lastSearchFilters?.tagIds.orEmpty().isEmpty())
        assertTrue(graph.source.lastSearchFilters?.statuses.orEmpty().isEmpty())
        val history = withTimeout(5_000) {
            graph.searchHistoryRepository.observeRecent(8).first { "A / B" in it }
        }
        assertTrue(history.contains("A / B"))
        assertFalse(savedStateHandle.contains(Destinations.ARG_AUTHOR_QUERY))
        assertNull(savedStateHandle.get<String>(Destinations.ARG_AUTHOR_QUERY))
    }

    @Test
    fun `searchAuthor clears tag filters and keeps the full author string`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.tags.isNotEmpty() } }
        viewModel.toggleQuickTag(graph.source.tags().first { it.id == "fantasy" })
        withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching }
        }
        assertEquals(setOf("fantasy"), viewModel.state.value.filters.tagIds)

        viewModel.searchAuthor("A / B")

        val state = withTimeout(5_000) {
            viewModel.state.first {
                it.hasSearched &&
                    !it.isSearching &&
                    it.activeQuery == "A / B" &&
                    graph.source.lastSearchFilters?.query == "A / B"
            }
        }
        assertEquals("A / B", state.activeQuery)
        assertEquals("A / B", state.query)
        assertTrue(state.filters.tagIds.isEmpty())
        assertTrue(state.filters.statuses.isEmpty())
        assertEquals(MangaSort.RELEVANCE, state.filters.sort)
        assertEquals("A / B", graph.source.lastSearchFilters?.query)
        assertEquals(MangaSort.RELEVANCE, graph.source.lastSearchFilters?.sort)
        val history = withTimeout(5_000) {
            graph.searchHistoryRepository.observeRecent(8).first { "A / B" in it }
        }
        assertTrue(history.contains("A / B"))
    }
}
