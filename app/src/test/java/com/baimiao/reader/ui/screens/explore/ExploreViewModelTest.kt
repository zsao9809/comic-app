package com.baimiao.reader.ui.screens.explore

import androidx.lifecycle.SavedStateHandle
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.core.model.toUserMessage
import com.baimiao.reader.data.local.SearchHistoryEntity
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
import org.junit.Assert.assertNotEquals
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
    fun `focus search request preserves the previous search and bumps the request counter`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }
        viewModel.submitQuery("山月")
        val before = withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching && it.results.isNotEmpty() }
        }
        val previousRequest = before.focusSearchRequest
        val previousSearchCalls = graph.source.searchCalls
        val previousPopularCalls = graph.source.popularCalls

        viewModel.requestFocusSearch()

        val state = withTimeout(5_000) {
            viewModel.state.first { it.focusSearchRequest == previousRequest + 1 }
        }
        assertEquals("山月", state.query)
        assertEquals("山月", state.activeQuery)
        assertTrue(state.hasSearched)
        assertEquals(listOf("山月记"), state.results.map { it.title })
        assertEquals(before.results, state.results)
        assertEquals(before.filters, state.filters)
        assertEquals(previousSearchCalls, graph.source.searchCalls)
        assertEquals(previousPopularCalls, graph.source.popularCalls)
    }

    @Test
    fun `focus search request keeps filtered results and filter state without reloading`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }
        viewModel.submitQuery("山月")
        withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching && it.results.isNotEmpty() }
        }
        val callsBeforeTag = graph.source.searchCalls
        viewModel.toggleQuickTag(graph.source.tags().first { it.id == "fantasy" })
        val before = withTimeout(5_000) {
            viewModel.state.first { state ->
                state.hasSearched &&
                    !state.isSearching &&
                    state.filters.tagIds == setOf("fantasy") &&
                    state.results.isNotEmpty() &&
                    graph.source.searchCalls > callsBeforeTag &&
                    graph.source.lastSearchFilters?.tagIds == setOf("fantasy")
            }
        }
        val previousRequest = before.focusSearchRequest
        val previousSearchCalls = graph.source.searchCalls
        val previousPopularCalls = graph.source.popularCalls

        viewModel.requestFocusSearch()

        val state = withTimeout(5_000) {
            viewModel.state.first { it.focusSearchRequest == previousRequest + 1 }
        }
        assertEquals("山月", state.query)
        assertEquals("山月", state.activeQuery)
        assertTrue(state.hasSearched)
        assertEquals(setOf("fantasy"), state.filters.tagIds)
        assertEquals(before.filters, state.filters)
        assertEquals(before.results, state.results)
        assertEquals(listOf("山月记"), state.results.map { it.title })
        assertEquals(previousSearchCalls, graph.source.searchCalls)
        assertEquals(previousPopularCalls, graph.source.popularCalls)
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
    fun `explore user messages are context-free and avoid raw codes and parse jargon`() {
        val http = SourceException.Http(418)
        val httpMessage = http.toUserMessage()
        assertEquals("加载失败，请稍后重试。", httpMessage)
        assertFalse(httpMessage.contains("418"))
        assertFalse(httpMessage.contains("错误码"))
        val parse = SourceException.Parse().toUserMessage()
        assertFalse(parse.contains("数据格式"))
        assertTrue(parse.contains("稍后重试"))
        val timeout = SourceException.Timeout().toUserMessage()
        assertTrue(timeout.contains("超时"))
        assertTrue(timeout.contains("稍后重试"))
    }

    @Test
    fun `sort-only selection is applied and counted instead of silently reset`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }

        viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))

        val state = withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching }
        }
        assertEquals(MangaSort.LATEST, state.filters.sort)
        assertEquals(MangaSort.LATEST, graph.source.lastSearchFilters?.sort)
        assertEquals(1, state.activeFilterCount)
    }

    @Test
    fun `quick tag supports multi selection when the source supports multi tag filtering`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.tags.isNotEmpty() } }

        viewModel.toggleQuickTag(graph.source.tags().first { it.id == "fantasy" })
        withTimeout(5_000) { viewModel.state.first { it.hasSearched && !it.isSearching } }
        viewModel.toggleQuickTag(graph.source.tags().first { it.id == "mystery" })

        val state = withTimeout(5_000) {
            viewModel.state.first { it.filters.tagIds == setOf("fantasy", "mystery") && !it.isSearching }
        }
        assertEquals(setOf("fantasy", "mystery"), graph.source.lastSearchFilters?.tagIds)
        assertEquals(setOf("fantasy", "mystery"), state.filters.tagIds)
    }

    @Test
    fun `source filter capabilities hide unsupported options and single-select tags`() = runBlocking {
        val restricted = CapabilitySource(
            id = "restricted",
            supportsSortFilter = false,
            supportsTagFilter = true,
            supportsMultiTagFilter = false,
            supportsStatusFilter = false,
        )
        val catalog = CatalogRepository(SourceRegistry(listOf(restricted)))
        graph.settingsRepository.setActiveSource(restricted.id)
        val viewModel = createViewModelWithCatalog(catalog)

        val state = withTimeout(5_000) {
            viewModel.state.first { it.sourceId == restricted.id && !it.isInitialLoading }
        }
        assertFalse(state.supportsSortFilter)
        assertTrue(state.supportedSorts.isEmpty())
        assertFalse(state.supportsStatusFilter)
        assertTrue(state.supportsTagFilter)
        assertFalse(state.supportsMultiTagFilter)

        viewModel.toggleQuickTag(SourceTag("t1", "奇幻", "题材"))
        withTimeout(5_000) { viewModel.state.first { it.hasSearched && !it.isSearching } }
        viewModel.toggleQuickTag(SourceTag("t2", "悬疑", "题材"))
        val single = withTimeout(5_000) {
            viewModel.state.first { it.filters.tagIds == setOf("t2") && !it.isSearching }
        }
        assertFalse("t1" in single.filters.tagIds)
        assertEquals(setOf("t2"), restricted.lastSearchFilters?.tagIds)

        viewModel.applyFilters(
            SearchFilters(
                tagIds = setOf("t1", "t2"),
                statuses = setOf(PublicationStatus.ONGOING),
                sort = MangaSort.LATEST,
            ),
        )
        val normalized = withTimeout(5_000) {
            viewModel.state.first { it.filters.tagIds == setOf("t1") && !it.isSearching }
        }
        assertTrue(normalized.filters.statuses.isEmpty())
        assertNotEquals(MangaSort.LATEST, normalized.filters.sort)
    }

    @Test
    fun `clear filters also clears sort-only selection`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }
        viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))
        withTimeout(5_000) { viewModel.state.first { it.hasSearched && !it.isSearching } }

        viewModel.clearFilters()

        val state = withTimeout(5_000) { viewModel.state.first { !it.hasSearched } }
        assertEquals(MangaSort.POPULAR, state.filters.sort)
        assertEquals(0, state.activeFilterCount)
    }

    @Test
    fun `manual refresh clears refreshing flag after failure`() = runBlocking {
        graph.source.failure = SourceException.Network()
        val viewModel = createViewModel()
        withTimeout(5_000) {
            viewModel.state.first { !it.isInitialLoading && it.error != null }
        }

        graph.source.failure = null
        viewModel.refresh()
        val recovered = withTimeout(5_000) {
            viewModel.state.first {
                !it.isRefreshing && it.error == null && it.popular.isNotEmpty()
            }
        }
        assertFalse(recovered.isRefreshing)
    }

    @Test
    fun `source switch preserves recent search history`() = runBlocking {
        val other = OtherFakeComicSource("other")
        val catalog = CatalogRepository(SourceRegistry(listOf(graph.source, other)))
        val viewModel = createViewModelWithCatalog(catalog)
        withTimeout(5_000) {
            viewModel.state.first { it.sourceId == graph.source.id && !it.isInitialLoading }
        }
        viewModel.submitQuery("山月")
        withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching && it.results.isNotEmpty() }
        }
        withTimeout(5_000) {
            viewModel.state.first { it.searchHistory.contains("山月") }
        }

        graph.settingsRepository.setActiveSource(other.id)

        val state = withTimeout(5_000) {
            viewModel.state.first { it.sourceId == other.id && !it.isInitialLoading }
        }
        assertEquals(listOf("山月"), state.searchHistory)
    }

    @Test
    fun `recreated view model restores persisted search history`() = runBlocking {
        graph.searchHistoryRepository.record("山月")

        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isInitialLoading && it.searchHistory.contains("山月") }
        }
        assertEquals(listOf("山月"), state.searchHistory)
    }

    @Test
    fun `recreated view model exposes all twenty retained search history entries`() = runBlocking {
        val dao = graph.database.searchHistoryDao()
        repeat(25) { index ->
            dao.upsert(SearchHistoryEntity("query-$index", 1_000L + index))
            dao.trim()
        }

        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isInitialLoading && it.searchHistory.size == 20 }
        }
        assertEquals((24 downTo 5).map { "query-$it" }, state.searchHistory)
    }

    @Test
    fun `attempted search is recorded even when the request fails`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }
        graph.source.failure = SourceException.Network()

        viewModel.submitQuery("山月")

        withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching && it.error != null }
        }
        val history = withTimeout(5_000) {
            graph.searchHistoryRepository.observeRecent().first { "山月" in it }
        }
        assertEquals(listOf("山月"), history)
    }

    @Test
    fun `search history is shown only while the search field is focused and entries exist`() {
        assertTrue(shouldShowSearchHistory(isFocused = true, searchHistory = listOf("山月")))
        assertFalse(shouldShowSearchHistory(isFocused = false, searchHistory = listOf("山月")))
        assertTrue(shouldShowSearchHistory(isFocused = true, searchHistory = listOf("山月", "夜航")))
        assertFalse(shouldShowSearchHistory(isFocused = true, searchHistory = emptyList()))
        assertFalse(shouldShowSearchHistory(isFocused = false, searchHistory = emptyList()))
    }

    @Test
    fun `grid scroll position is stored and reset when a new search starts`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }

        viewModel.onGridScrollChanged(7, 128)
        assertEquals(7, viewModel.initialGridFirstVisibleItemIndex)
        assertEquals(128, viewModel.initialGridFirstVisibleItemScrollOffset)

        viewModel.submitQuery("山月")

        assertEquals(0, viewModel.initialGridFirstVisibleItemIndex)
        assertEquals(0, viewModel.initialGridFirstVisibleItemScrollOffset)
    }

    @Test
    fun `filter draft saver round trips all filter fields`() {
        val original = SearchFilters(
            query = "山月",
            tagIds = linkedSetOf("fantasy", "mystery"),
            statuses = setOf(PublicationStatus.ONGOING, PublicationStatus.COMPLETED),
            sort = MangaSort.YEAR,
            translatedLanguage = "zh",
        )
        val restored = decodeSearchFilters(encodeSearchFilters(original))
        assertEquals(original, restored)
    }
}

private class CapabilitySource(
    override val id: String,
    override val supportsSortFilter: Boolean = true,
    override val supportsTagFilter: Boolean = true,
    override val supportsMultiTagFilter: Boolean = true,
    override val supportsStatusFilter: Boolean = true,
) : ComicSource {
    override val name: String = "Capability $id"
    override val description: String = "Capability source for tests"
    override val websiteUrl: String = "https://example.invalid/$id"
    override val supportsLatest: Boolean = true
    override val supportedSorts: Set<MangaSort> =
        if (supportsSortFilter) MangaSort.entries.toSet() else emptySet()

    var lastSearchFilters: SearchFilters? = null

    override suspend fun popular(limit: Int, offset: Int): MangaListPage =
        MangaListPage(emptyList(), hasMore = false, total = 0)

    override suspend fun latest(limit: Int, offset: Int): MangaListPage =
        MangaListPage(emptyList(), hasMore = false, total = 0)

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage {
        lastSearchFilters = filters
        return MangaListPage(emptyList(), hasMore = false, total = 0)
    }

    override suspend fun manga(mangaId: String): Manga =
        Manga(sourceId = id, id = mangaId, title = "Result")

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage =
        ChapterListPage(emptyList(), hasMore = false, total = 0)

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = emptyList()

    override suspend fun tags(): List<SourceTag> = listOf(
        SourceTag("t1", "奇幻", "题材"),
        SourceTag("t2", "悬疑", "题材"),
    )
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
