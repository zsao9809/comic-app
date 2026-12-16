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
import com.baimiao.reader.core.model.toUserMessage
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
class ExploreViewModelHandoffTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    private lateinit var graph: TestGraph
    private lateinit var otherSource: StubSource

    @Before
    fun setUp() = runBlocking {
        graph = TestGraph()
        graph.settingsRepository.setActiveSource(graph.source.id)
        otherSource = StubSource(id = "other")
    }

    @After
    fun tearDown() {
        graph.close()
    }

    private fun createViewModel(
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        catalogRepository: CatalogRepository = graph.catalogRepository,
    ) = graph.track(
        ExploreViewModel(
            catalogRepository = catalogRepository,
            settingsRepository = graph.settingsRepository,
            searchHistoryRepository = graph.searchHistoryRepository,
            savedStateHandle = savedStateHandle,
        ),
    )

    @Test
    fun `author handoff switches active source and searches that source`() = runBlocking {
        val catalog = CatalogRepository(SourceRegistry(listOf(graph.source, otherSource)))
        val savedStateHandle = SavedStateHandle(
            mapOf(
                Destinations.ARG_AUTHOR_QUERY to "A / B",
                Destinations.ARG_SEARCH_SOURCE_ID to otherSource.id,
            ),
        )
        val viewModel = createViewModel(savedStateHandle, catalog)

        val state = withTimeout(5_000) {
            viewModel.state.first {
                it.sourceId == otherSource.id &&
                    it.hasSearched &&
                    !it.isSearching &&
                    it.activeQuery == "A / B"
            }
        }

        assertEquals("A / B", state.query)
        assertEquals(otherSource.id, state.sourceId)
        assertEquals(MangaSort.RELEVANCE, state.filters.sort)
        assertTrue(state.filters.tagIds.isEmpty())
        assertTrue(state.filters.statuses.isEmpty())
        assertEquals("A / B", otherSource.lastSearchFilters?.query)
        assertEquals(MangaSort.RELEVANCE, otherSource.lastSearchFilters?.sort)
        assertEquals(otherSource.id, graph.settingsRepository.current().activeSourceId)
        assertFalse(savedStateHandle.contains(Destinations.ARG_AUTHOR_QUERY))
        assertFalse(savedStateHandle.contains(Destinations.ARG_SEARCH_SOURCE_ID))
    }

    @Test
    fun `tag search strips leading hash and clears prior filters on requested source`() = runBlocking {
        val catalog = CatalogRepository(SourceRegistry(listOf(graph.source, otherSource)))
        val viewModel = createViewModel(catalogRepository = catalog)
        withTimeout(5_000) { viewModel.state.first { it.tags.isNotEmpty() } }
        viewModel.toggleQuickTag(graph.source.tags().first { it.id == "fantasy" })
        withTimeout(5_000) { viewModel.state.first { it.hasSearched && !it.isSearching } }

        viewModel.searchTag("##奇幻", sourceId = otherSource.id)

        val state = withTimeout(5_000) {
            viewModel.state.first {
                it.sourceId == otherSource.id &&
                    it.hasSearched &&
                    !it.isSearching &&
                    it.activeQuery == "奇幻"
            }
        }
        assertEquals("奇幻", state.query)
        assertEquals("奇幻", state.filters.query)
        assertTrue(state.filters.tagIds.isEmpty())
        assertTrue(state.filters.statuses.isEmpty())
        assertEquals(MangaSort.RELEVANCE, state.filters.sort)
        assertEquals("奇幻", otherSource.lastSearchFilters?.query)
        assertEquals(otherSource.id, graph.settingsRepository.current().activeSourceId)
    }

    @Test
    fun `focus search request preserves old search state and increments signal`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { !it.isInitialLoading } }
        viewModel.submitQuery("山月")
        val before = withTimeout(5_000) {
            viewModel.state.first { it.hasSearched && !it.isSearching && it.results.isNotEmpty() }
        }
        val previousSearchCalls = graph.source.searchCalls
        val previousPopularCalls = graph.source.popularCalls

        viewModel.requestFocusSearch()

        val state = viewModel.state.value
        assertTrue(state.hasSearched)
        assertEquals("山月", state.query)
        assertEquals("山月", state.activeQuery)
        assertEquals(before.results, state.results)
        assertEquals(before.filters, state.filters)
        assertEquals(before.focusSearchRequest + 1, state.focusSearchRequest)
        assertEquals(previousSearchCalls, graph.source.searchCalls)
        assertEquals(previousPopularCalls, graph.source.popularCalls)
    }

    @Test
    fun `saved focus flag is consumed and requests focus once`() = runBlocking {
        val savedStateHandle = SavedStateHandle(
            mapOf(Destinations.ARG_FOCUS_SEARCH to true),
        )
        val viewModel = createViewModel(savedStateHandle)

        val state = withTimeout(5_000) {
            viewModel.state.first { it.focusSearchRequest == 1 }
        }
        assertEquals(1, state.focusSearchRequest)
        assertFalse(savedStateHandle.contains(Destinations.ARG_FOCUS_SEARCH))
    }

    @Test
    fun `tag normalization strips surrounding whitespace and every leading hash`() {
        assertEquals("奇幻", normalizeTagQuery("  ##奇幻  "))
        assertEquals("", normalizeTagQuery("#"))
    }

    @Test
    fun `explore error messages hide raw codes and parse jargon`() {
        val timeout = SourceException.Timeout().toUserMessage()
        assertTrue(timeout.contains("超时"))
        val httpMessage = SourceException.Http(418).toUserMessage()
        assertEquals("加载失败，请稍后重试。", httpMessage)
        assertFalse(httpMessage.contains("418"))
        assertFalse(httpMessage.contains("错误码"))
        val parseMessage = SourceException.Parse().toUserMessage()
        assertFalse(parseMessage.contains("数据格式"))
    }

    private class StubSource(
        override val id: String,
    ) : ComicSource {
        override val name: String = "Stub $id"
        override val description: String = "Stub source for tests"
        override val websiteUrl: String = "https://example.invalid"
        override val supportsLatest: Boolean = true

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
            val results = listOf(
                Manga(
                    sourceId = id,
                    id = "search-result",
                    title = "异源作品",
                    tags = listOf("奇幻"),
                ),
            )
            return MangaListPage(results, hasMore = false, total = results.size)
        }

        override suspend fun manga(mangaId: String): Manga =
            Manga(sourceId = id, id = mangaId, title = "异源作品")

        override suspend fun chapters(
            mangaId: String,
            offset: Int,
            limit: Int,
        ): ChapterListPage = ChapterListPage(emptyList(), hasMore = false, total = 0)

        override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> =
            emptyList()

        override suspend fun tags(): List<SourceTag> =
            listOf(SourceTag("fantasy", "奇幻", "题材"))
    }
}
