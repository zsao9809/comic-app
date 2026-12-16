package com.baimiao.reader.ui.screens.search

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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchResultsViewModelTest {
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

    private fun savedStateHandle(query: String?, sourceId: String?): SavedStateHandle {
        val args = mutableMapOf<String, Any>()
        if (query != null) args["query"] = query
        if (sourceId != null) args[Destinations.ARG_SOURCE_ID] = sourceId
        return SavedStateHandle(args)
    }

    private fun createViewModel(
        query: String?,
        sourceId: String?,
        source: RecordingSource,
        extraSources: List<ComicSource> = listOf(graph.source),
    ): SearchResultsViewModel {
        val registry = SourceRegistry(extraSources + source)
        return graph.track(
            SearchResultsViewModel(
                savedStateHandle = savedStateHandle(query, sourceId),
                catalogRepository = CatalogRepository(registry),
                searchHistoryRepository = graph.searchHistoryRepository,
                sources = registry,
            ),
        )
    }

    @Test
    fun `initial load queries specified source without switching active source and records history`() =
        runBlocking {
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportedSorts = setOf(MangaSort.POPULAR, MangaSort.LATEST),
            )
            target.handler = { _, _ ->
                MangaListPage(
                    items = listOf(
                        manga(target.id, "m1", "山月记"),
                        manga(target.id, "m2", "夜航"),
                    ),
                    hasMore = false,
                    total = 2,
                )
            }
            val viewModel = createViewModel(
                query = " 山月 ",
                sourceId = " target ",
                source = target,
            )

            val state = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.results.isNotEmpty() }
            }

            assertEquals("山月", state.query)
            assertEquals(target.id, state.sourceId)
            assertEquals(target.name, state.sourceName)
            assertEquals(listOf("山月记", "夜航"), state.results.map { it.title })
            assertEquals(2, state.total)
            assertFalse(state.hasMore)
            assertNull(state.error)
            assertEquals(1, target.searchCalls)
            assertEquals(listOf(0), target.searchOffsets)
            assertEquals("山月", target.lastSearchFilters?.query)
            assertEquals(MangaSort.POPULAR, target.lastSearchFilters?.sort)
            assertEquals(0, graph.source.searchCalls)
            assertEquals(graph.source.id, graph.settingsRepository.current().activeSourceId)

            val history = withTimeout(5_000) {
                graph.searchHistoryRepository.observeRecent(8).first { it.isNotEmpty() }
            }
            assertEquals(listOf("山月"), history)
        }

    @Test
    fun `empty supported sorts fall back to relevance when searching a query`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源", supportedSorts = emptySet())
        target.handler = { _, _ ->
            MangaListPage(items = emptyList(), hasMore = false, total = 0)
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading }
        }

        assertEquals(MangaSort.RELEVANCE, target.lastSearchFilters?.sort)
        assertNull(state.error)
        assertTrue(state.results.isEmpty())
    }

    @Test
    fun `load more appends distinct results and stops on zero growth`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源")
        target.handler = { _, offset ->
            when (offset) {
                0 -> MangaListPage(
                    items = listOf(
                        manga(target.id, "m1", "一"),
                        manga(target.id, "m2", "二"),
                    ),
                    hasMore = true,
                    total = 5,
                )
                2 -> MangaListPage(
                    items = listOf(
                        manga(target.id, "m2", "二"),
                        manga(target.id, "m3", "三"),
                    ),
                    hasMore = true,
                    total = 5,
                )
                else -> MangaListPage(
                    items = listOf(manga(target.id, "m3", "三")),
                    hasMore = true,
                    total = 5,
                )
            }
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
        val initial = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.size == 2 }
        }
        assertTrue(initial.hasMore)

        viewModel.loadMore()
        val appended = withTimeout(5_000) {
            viewModel.state.first { !it.isLoadingMore && it.results.size == 3 }
        }
        assertEquals(listOf("m1", "m2", "m3"), appended.results.map { it.id })
        assertEquals(listOf(0, 2), target.searchOffsets)
        assertTrue(appended.hasMore)

        viewModel.loadMore()
        val stopped = withTimeout(5_000) {
            viewModel.state.first { !it.isLoadingMore && !it.hasMore }
        }
        assertEquals(listOf("m1", "m2", "m3"), stopped.results.map { it.id })
        assertEquals(listOf(0, 2, 3), target.searchOffsets)
        assertNull(stopped.error)

        viewModel.loadMore()
        assertEquals(listOf(0, 2, 3), target.searchOffsets)
        assertEquals(3, target.searchCalls)
    }

    @Test
    fun `load more stops pagination when the next page is empty`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源")
        target.handler = { _, offset ->
            if (offset == 0) {
                MangaListPage(
                    items = listOf(manga(target.id, "m1", "一")),
                    hasMore = true,
                    total = 2,
                )
            } else {
                MangaListPage(items = emptyList(), hasMore = true, total = 2)
            }
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
        withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.size == 1 }
        }

        viewModel.loadMore()

        val stopped = withTimeout(5_000) {
            viewModel.state.first { !it.isLoadingMore && !it.hasMore }
        }
        assertEquals(listOf("m1"), stopped.results.map { it.id })
        assertEquals(listOf(0, 1), target.searchOffsets)
    }

    @Test
    fun `initial error records attempted query and retry clears state before reloading`() =
        runBlocking {
            val target = RecordingSource(id = "target", name = "目标内容源")
            val gate = CompletableDeferred<Unit>()
            var fail = true
            target.handler = { _, _ ->
                if (fail) {
                    throw SourceException.Network()
                }
                gate.await()
                MangaListPage(
                    items = listOf(manga(target.id, "m1", "山月记")),
                    hasMore = false,
                    total = 1,
                )
            }
            val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)

            val failed = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.error != null }
            }
            assertTrue(failed.error is SourceException.Network)
            assertTrue(failed.results.isEmpty())
            assertFalse(failed.isLoadingMore)
            assertNull(failed.total)
            val history = withTimeout(5_000) {
                graph.searchHistoryRepository.observeRecent(8).first { "山月" in it }
            }
            assertEquals(listOf("山月"), history)

            fail = false
            viewModel.retry()

            val reloading = viewModel.state.value
            assertTrue(reloading.isLoading)
            assertFalse(reloading.isLoadingMore)
            assertTrue(reloading.results.isEmpty())
            assertNull(reloading.total)
            assertFalse(reloading.hasMore)
            assertNull(reloading.error)

            gate.complete(Unit)
            val recovered = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.error == null && it.results.isNotEmpty() }
            }
            assertEquals(listOf("m1"), recovered.results.map { it.id })
            assertEquals(1, recovered.total)
            assertEquals(listOf(0, 0), target.searchOffsets)
        }

    @Test
    fun `load more error preserves results and retry restarts from offset zero`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源")
        var call = 0
        target.handler = { _, offset ->
            call++
            when (call) {
                1 -> MangaListPage(
                    items = listOf(
                        manga(target.id, "m1", "一"),
                        manga(target.id, "m2", "二"),
                    ),
                    hasMore = true,
                    total = 3,
                )
                2 -> {
                    assertEquals(2, offset)
                    throw SourceException.Timeout()
                }
                else -> {
                    assertEquals(0, offset)
                    MangaListPage(
                        items = listOf(manga(target.id, "m3", "三")),
                        hasMore = false,
                        total = 1,
                    )
                }
            }
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
        withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.size == 2 }
        }

        viewModel.loadMore()

        val failedMore = withTimeout(5_000) {
            viewModel.state.first { !it.isLoadingMore && it.error != null }
        }
        assertEquals(listOf("m1", "m2"), failedMore.results.map { it.id })
        assertTrue(failedMore.error is SourceException.Timeout)
        assertTrue(failedMore.hasMore)
        assertEquals(3, failedMore.total)

        viewModel.retry()

        val reloaded = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.error == null && it.results.size == 1 }
        }
        assertEquals(listOf("m3"), reloaded.results.map { it.id })
        assertEquals(listOf(0, 2, 0), target.searchOffsets)
    }

    @Test
    fun `retry while loading more cancels stale page and keeps fresh results`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源")
        val loadMoreGate = CompletableDeferred<Unit>()
        var call = 0
        target.handler = { _, _ ->
            call++
            when (call) {
                1 -> MangaListPage(
                    items = listOf(
                        manga(target.id, "m1", "一"),
                        manga(target.id, "m2", "二"),
                    ),
                    hasMore = true,
                    total = 3,
                )
                2 -> {
                    loadMoreGate.await()
                    MangaListPage(
                        items = listOf(manga(target.id, "m3", "三")),
                        hasMore = false,
                        total = 3,
                    )
                }
                else -> MangaListPage(
                    items = listOf(manga(target.id, "m4", "四")),
                    hasMore = false,
                    total = 1,
                )
            }
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
        withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.size == 2 }
        }

        viewModel.loadMore()
        withTimeout(5_000) { viewModel.state.first { it.isLoadingMore } }
        assertEquals(listOf("m1", "m2"), viewModel.state.value.results.map { it.id })

        viewModel.retry()

        val fresh = withTimeout(5_000) {
            viewModel.state.first {
                !it.isLoading &&
                    !it.isLoadingMore &&
                    it.error == null &&
                    it.results.map { manga -> manga.id } == listOf("m4")
            }
        }
        assertEquals(listOf("m4"), fresh.results.map { it.id })
        assertEquals(listOf(0, 2, 0), target.searchOffsets)
        loadMoreGate.complete(Unit)
        assertEquals(listOf("m4"), viewModel.state.value.results.map { it.id })
    }

    @Test
    fun `blank query reports validation error without searching or recording history`() =
        runBlocking {
            val target = RecordingSource(id = "target", name = "目标内容源")
            val viewModel = createViewModel(query = "   ", sourceId = target.id, source = target)

            val state = viewModel.state.value
            assertFalse(state.isLoading)
            assertFalse(state.isLoadingMore)
            assertTrue(
                state.error is SourceException.NotFound ||
                    state.error is SourceException.Unknown,
            )
            assertTrue(state.results.isEmpty())
            assertEquals(0, target.searchCalls)
            val history = withTimeout(5_000) {
                graph.searchHistoryRepository.observeRecent(8).first { it.isEmpty() }
            }
            assertTrue(history.isEmpty())
        }

    @Test
    fun `missing source argument reports error without querying the default source`() =
        runBlocking {
            val target = RecordingSource(id = "target", name = "目标内容源")
            val viewModel = createViewModel(query = "山月", sourceId = null, source = target)

            val state = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading }
            }
            assertTrue(
                state.error is SourceException.NotFound ||
                    state.error is SourceException.Unknown,
            )
            assertTrue(state.results.isEmpty())
            assertEquals(0, target.searchCalls)
        }

    @Test
    fun `unknown source id reports error without falling back to the default source`() =
        runBlocking {
            val target = RecordingSource(id = "target", name = "目标内容源")
            val viewModel = createViewModel(query = "山月", sourceId = "missing", source = target)

            val state = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading }
            }
            assertTrue(
                state.error is SourceException.NotFound ||
                    state.error is SourceException.Unknown,
            )
            assertTrue(state.results.isEmpty())
            assertEquals(0, target.searchCalls)
        }
}

private fun manga(sourceId: String, id: String, title: String): Manga =
    Manga(sourceId = sourceId, id = id, title = title)

private class RecordingSource(
    override val id: String,
    override val name: String = "Source $id",
    override val supportedSorts: Set<MangaSort> = MangaSort.entries.toSet(),
) : ComicSource {
    override val description: String = "Recording source for search result tests"
    override val websiteUrl: String = "https://example.invalid/$id"
    override val supportsLatest: Boolean = true

    var handler: suspend (SearchFilters, Int) -> MangaListPage =
        { _, _ -> MangaListPage(emptyList(), hasMore = false, total = 0) }
    var searchCalls = 0
    val searchOffsets = mutableListOf<Int>()
    var lastSearchFilters: SearchFilters? = null

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage {
        searchCalls++
        searchOffsets += offset
        lastSearchFilters = filters
        return handler(filters, offset)
    }

    override suspend fun popular(limit: Int, offset: Int): MangaListPage =
        MangaListPage(emptyList(), hasMore = false, total = 0)

    override suspend fun latest(limit: Int, offset: Int): MangaListPage =
        MangaListPage(emptyList(), hasMore = false, total = 0)

    override suspend fun manga(mangaId: String): Manga =
        Manga(sourceId = id, id = mangaId, title = "Manga $mangaId")

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage =
        ChapterListPage(emptyList(), hasMore = false, total = 0)

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> =
        emptyList()

    override suspend fun tags(): List<SourceTag> = emptyList()
}
