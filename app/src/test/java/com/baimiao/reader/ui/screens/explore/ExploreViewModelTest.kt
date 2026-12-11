package com.baimiao.reader.ui.screens.explore

import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExploreViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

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

    private fun createViewModel() = ExploreViewModel(
        catalogRepository = graph.catalogRepository,
        settingsRepository = graph.settingsRepository,
        searchHistoryRepository = graph.searchHistoryRepository,
    )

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
}
