package com.baimiao.reader.ui.screens.explore

import androidx.lifecycle.SavedStateHandle
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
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
    ) = createViewModelWithCatalog(graph.catalogRepository, savedStateHandle)

    private fun createViewModelWithCatalog(
        catalogRepository: CatalogRepository,
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
    ) = graph.track(ExploreViewModel(
        catalogRepository = catalogRepository,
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

    @Test
    fun `author handoff carries source id and switches the active source`() = runBlocking {
        val other = OtherFakeComicSource("other")
        val catalog = CatalogRepository(SourceRegistry(listOf(graph.source, other)))
        val savedStateHandle = SavedStateHandle(
            mapOf(
                Destinations.ARG_AUTHOR_QUERY to "A / B",
                Destinations.ARG_SEARCH_SOURCE_ID to "other",
            ),
        )
        val viewModel = createViewModelWithCatalog(catalog, savedStateHandle)

        val state = withTimeout(5_000) {
            viewModel.state.first {
                it.sourceId == "other" &&
                    it.hasSearched &&
                    !it.isSearching &&
                    it.activeQuery == "A / B"
            }
        }

        assertEquals("other", state.sourceId)
        assertEquals("A / B", state.activeQuery)
        assertTrue(state.filters.tagIds.isEmpty())
        assertTrue(state.filters.statuses.isEmpty())
        assertEquals(MangaSort.RELEVANCE, state.filters.sort)
        assertEquals("other", graph.settingsRepository.current().activeSourceId)
        assertEquals("A / B", other.lastSearchFilters?.query)
        assertEquals(MangaSort.RELEVANCE, other.lastSearchFilters?.sort)
        assertTrue(other.lastSearchFilters?.tagIds.orEmpty().isEmpty())
        assertEquals(0, graph.source.searchCalls)
        assertFalse(savedStateHandle.contains(Destinations.ARG_AUTHOR_QUERY))
        assertFalse(savedStateHandle.contains(Destinations.ARG_SEARCH_SOURCE_ID))
    }

    @Test
    fun `tag search strips leading hashes and resets previous filters`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.tags.isNotEmpty() } }
        viewModel.toggleQuickTag(graph.source.tags().first { it.id == "fantasy" })
        withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching }
        }
        assertEquals(setOf("fantasy"), viewModel.state.value.filters.tagIds)

        viewModel.searchTag("#奇幻")

        val state = withTimeout(5_000) {
            viewModel.state.first {
                it.hasSearched &&
                    !it.isSearching &&
                    it.activeQuery == "奇幻" &&
                    graph.source.lastSearchFilters?.query == "奇幻"
            }
        }
        assertEquals("奇幻", state.query)
        assertEquals("奇幻", state.activeQuery)
        assertTrue(state.filters.tagIds.isEmpty())
        assertTrue(state.filters.statuses.isEmpty())
        assertEquals(MangaSort.RELEVANCE, state.filters.sort)
        assertEquals("奇幻", graph.source.lastSearchFilters?.query)
        assertEquals("奇幻", normalizeTagQuery(" ##奇幻 "))
    }

    @Test
    fun `focus search request clears the previous search and bumps the request counter`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }
        viewModel.submitQuery("山月")
        withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching && it.results.isNotEmpty() }
        }
        val previousRequest = viewModel.state.value.focusSearchRequest

        viewModel.requestFocusSearch()

        val state = withTimeout(5_000) {
            viewModel.state.first {
                it.focusSearchRequest == previousRequest + 1 && !it.hasSearched
            }
        }
        assertEquals("", state.query)
        assertEquals("", state.activeQuery)
        assertTrue(state.results.isEmpty())
        assertTrue(state.filters.tagIds.isEmpty())
        assertEquals(MangaSort.POPULAR, state.filters.sort)
    }

    @Test
    fun `saved focus flag is consumed once and requests search focus`() = runBlocking {
        val savedStateHandle = SavedStateHandle(
            mapOf(Destinations.ARG_FOCUS_SEARCH to true),
        )
        val viewModel = createViewModel(savedStateHandle)

        val state = withTimeout(5_000) {
            viewModel.state.first { it.focusSearchRequest == 1 && !it.isInitialLoading }
        }

        assertEquals("", state.query)
        assertFalse(state.hasSearched)
        assertFalse(savedStateHandle.contains(Destinations.ARG_FOCUS_SEARCH))
    }

    @Test
    fun `explore user messages avoid raw codes and use context`() {
        val http = SourceException.Http(418)
        assertEquals(
            "加载失败，请稍后重试。",
            http.toExploreUserMessage(ExploreErrorContext.SEARCH),
        )
        assertFalse(http.toExploreUserMessage(ExploreErrorContext.SEARCH).contains("418"))
        assertFalse(http.toExploreUserMessage(ExploreErrorContext.SEARCH).contains("错误码"))
        val parse = SourceException.Parse()
        assertFalse(parse.toExploreUserMessage(ExploreErrorContext.SEARCH).contains("数据格式"))
        val timeout = SourceException.Timeout()
        assertTrue(timeout.toExploreUserMessage(ExploreErrorContext.SEARCH).contains("搜索"))
        assertTrue(timeout.toExploreUserMessage(ExploreErrorContext.RANKING).contains("热门"))
        assertTrue(timeout.toExploreUserMessage(ExploreErrorContext.LOAD_MORE).contains("加载更多"))
    }
}

private class OtherFakeComicSource(override val id: String) : ComicSource {
    override val name: String = "Other source"
    override val description: String = "Deterministic second source for tests"
    override val websiteUrl: String = "https://example.invalid/other"
    override val supportsLatest: Boolean = true

    var searchCalls = 0
    var lastSearchFilters: SearchFilters? = null

    private val items = listOf(
        Manga(
            sourceId = id,
            id = "o1",
            title = "另一本",
            author = "别的作者",
            tags = listOf("悬疑"),
        ),
    )

    override suspend fun popular(limit: Int, offset: Int): MangaListPage =
        MangaListPage(items.drop(offset).take(limit), hasMore = false, total = items.size)

    override suspend fun latest(limit: Int, offset: Int): MangaListPage =
        MangaListPage(items.drop(offset).take(limit), hasMore = false, total = items.size)

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage {
        searchCalls++
        lastSearchFilters = filters
        val result = items.filter { item ->
            filters.query.isBlank() || item.title.contains(filters.query)
        }
        return MangaListPage(result.drop(offset).take(limit), hasMore = false, total = result.size)
    }

    override suspend fun manga(mangaId: String): Manga = items.first()

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage =
        ChapterListPage(emptyList(), hasMore = false, total = 0)

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = emptyList()

    override suspend fun tags(): List<SourceTag> = listOf(SourceTag("fantasy", "奇幻", "题材"))

    override fun sortFor(query: String, sort: MangaSort): MangaSort = sort
}
