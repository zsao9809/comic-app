package com.baimiao.reader.ui.screens.search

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
import com.baimiao.reader.data.local.SearchHistoryDao
import com.baimiao.reader.data.local.SearchHistoryEntity
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.SearchHistoryRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import com.baimiao.reader.ui.navigation.Destinations
import kotlinx.coroutines.CancellationException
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
        searchHistoryRepository: SearchHistoryRepository = graph.searchHistoryRepository,
    ): SearchResultsViewModel {
        val registry = SourceRegistry(extraSources + source)
        return graph.track(
            SearchResultsViewModel(
                savedStateHandle = savedStateHandle(query, sourceId),
                catalogRepository = CatalogRepository(registry),
                searchHistoryRepository = searchHistoryRepository,
                sources = registry,
            ),
        )
    }

    private fun countingHistoryRepository(): Pair<CountingSearchHistoryDao, SearchHistoryRepository> {
        val dao = CountingSearchHistoryDao(graph.database.searchHistoryDao())
        return dao to SearchHistoryRepository(dao = dao, time = graph.time)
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
            val (historyDao, historyRepository) = countingHistoryRepository()
            val viewModel = createViewModel(
                query = " 山月 ",
                sourceId = " target ",
                source = target,
                searchHistoryRepository = historyRepository,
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
            assertEquals(setOf(MangaSort.POPULAR, MangaSort.LATEST), state.supportedSorts)
            assertTrue(state.supportsSortFilter)
            assertTrue(state.supportsStatusFilter)
            assertTrue(state.supportsStatusWithQuery)
            assertTrue(state.supportsTagFilter)
            assertTrue(state.supportsTagWithQuery)
            assertTrue(state.supportsMultiTagFilter)
            assertEquals(
                SearchFilters(query = "山月", sort = MangaSort.POPULAR),
                state.filters,
            )
            assertEquals(0, state.activeFilterCount)
            assertEquals(1, target.searchCalls)
            assertEquals(listOf(0), target.searchOffsets)
            assertEquals("山月", target.lastSearchFilters?.query)
            assertEquals(MangaSort.POPULAR, target.lastSearchFilters?.sort)
            assertEquals(0, graph.source.searchCalls)
            assertEquals(graph.source.id, graph.settingsRepository.current().activeSourceId)

            val history = withTimeout(5_000) {
                historyRepository.observeRecent(8).first { it.isNotEmpty() }
            }
            assertEquals(listOf("山月"), history)
            assertEquals(1, historyDao.upsertCount)
            assertEquals(listOf("山月"), historyDao.upsertedQueries)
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

        assertEquals(emptySet<MangaSort>(), state.supportedSorts)
        assertFalse(state.supportsSortFilter)
        assertEquals(
            SearchFilters(query = "山月", sort = MangaSort.RELEVANCE),
            state.filters,
        )
        assertEquals(0, state.activeFilterCount)
        assertEquals(MangaSort.RELEVANCE, target.lastSearchFilters?.sort)
        assertEquals(
            SearchFilters(query = "山月", sort = MangaSort.RELEVANCE),
            target.lastSearchFilters,
        )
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
            val (historyDao, historyRepository) = countingHistoryRepository()
            val viewModel = createViewModel(
                query = "山月",
                sourceId = target.id,
                source = target,
                searchHistoryRepository = historyRepository,
            )

            val failed = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.error != null }
            }
            assertTrue(failed.error is SourceException.Network)
            assertTrue(failed.results.isEmpty())
            assertFalse(failed.isLoadingMore)
            assertNull(failed.total)
            val history = withTimeout(5_000) {
                historyRepository.observeRecent(8).first { "山月" in it }
            }
            assertEquals(listOf("山月"), history)
            assertEquals(1, historyDao.upsertCount)

            fail = false
            viewModel.retry()

            val reloading = viewModel.state.value
            assertTrue(reloading.isLoading)
            assertFalse(reloading.isLoadingMore)
            assertFalse(reloading.isRefreshing)
            assertTrue(reloading.results.isEmpty())
            assertNull(reloading.total)
            assertFalse(reloading.hasMore)
            assertNull(reloading.error)

            gate.complete(Unit)
            val recovered = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.error == null && it.results.isNotEmpty() }
            }
            assertFalse(recovered.isLoadingMore)
            assertFalse(recovered.isRefreshing)
            assertEquals(listOf("m1"), recovered.results.map { it.id })
            assertEquals(1, recovered.total)
            assertEquals(listOf(0, 0), target.searchOffsets)
            assertEquals(1, historyDao.upsertCount)
            assertEquals(listOf("山月"), historyDao.upsertedQueries)
        }

    @Test
    fun `retry after load more error restarts from offset zero and replaces results`() = runBlocking {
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
        val (historyDao, historyRepository) = countingHistoryRepository()
        val viewModel = createViewModel(
            query = "山月",
            sourceId = target.id,
            source = target,
            searchHistoryRepository = historyRepository,
        )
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
        val history = withTimeout(5_000) {
            historyRepository.observeRecent(8).first { it.isNotEmpty() }
        }
        assertEquals(listOf("山月"), history)
        assertEquals(1, historyDao.upsertCount)
        assertEquals(listOf("山月"), historyDao.upsertedQueries)
    }

    @Test
    fun `load more error preserves results and load more retry fetches next offset without resetting`() =
        runBlocking {
            val target = RecordingSource(id = "target", name = "目标内容源")
            val retryGate = CompletableDeferred<Unit>()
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
                        total = 4,
                    )
                    2 -> {
                        assertEquals(2, offset)
                        throw SourceException.Timeout()
                    }
                    3 -> {
                        assertEquals(2, offset)
                        retryGate.await()
                        MangaListPage(
                            items = listOf(
                                manga(target.id, "m2", "二"),
                                manga(target.id, "m3", "三"),
                            ),
                            hasMore = true,
                            total = 4,
                        )
                    }
                    else -> {
                        assertEquals(3, offset)
                        MangaListPage(
                            items = listOf(manga(target.id, "m4", "四")),
                            hasMore = false,
                            total = 4,
                        )
                    }
                }
            }
            val (historyDao, historyRepository) = countingHistoryRepository()
            val viewModel = createViewModel(
                query = "山月",
                sourceId = target.id,
                source = target,
                searchHistoryRepository = historyRepository,
            )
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
            assertEquals(4, failedMore.total)
            assertEquals(listOf(0, 2), target.searchOffsets)

            viewModel.loadMore()

            val retrying = viewModel.state.value
            assertTrue(retrying.isLoadingMore)
            assertNull(retrying.error)
            assertFalse(retrying.isLoading)
            assertFalse(retrying.isRefreshing)
            assertEquals(listOf("m1", "m2"), retrying.results.map { it.id })
            assertTrue(retrying.hasMore)
            assertEquals(4, retrying.total)
            assertEquals(listOf(0, 2, 2), target.searchOffsets)

            retryGate.complete(Unit)
            val appended = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isLoadingMore &&
                        it.error == null &&
                        it.results.map { manga -> manga.id } == listOf("m1", "m2", "m3")
                }
            }
            assertTrue(appended.hasMore)
            assertEquals(4, appended.total)
            assertEquals(listOf(0, 2, 2), target.searchOffsets)

            viewModel.loadMore()
            val completed = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isLoadingMore &&
                        it.error == null &&
                        !it.hasMore &&
                        it.results.map { manga -> manga.id } == listOf("m1", "m2", "m3", "m4")
                }
            }
            assertEquals(4, completed.total)
            assertEquals(listOf(0, 2, 2, 3), target.searchOffsets)
            val history = withTimeout(5_000) {
                historyRepository.observeRecent(8).first { it.isNotEmpty() }
            }
            assertEquals(listOf("山月"), history)
            assertEquals(1, historyDao.upsertCount)
            assertEquals(listOf("山月"), historyDao.upsertedQueries)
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
        val (historyDao, historyRepository) = countingHistoryRepository()
        val viewModel = createViewModel(
            query = "山月",
            sourceId = target.id,
            source = target,
            searchHistoryRepository = historyRepository,
        )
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
        val history = withTimeout(5_000) {
            historyRepository.observeRecent(8).first { it.isNotEmpty() }
        }
        assertEquals(listOf("山月"), history)
        assertEquals(1, historyDao.upsertCount)
        assertEquals(listOf("山月"), historyDao.upsertedQueries)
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
            viewModel.refresh()
            assertEquals(state, viewModel.state.value)
            viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))
            assertEquals(state, viewModel.state.value)
            assertEquals(0, target.searchCalls)
            assertEquals(0, target.tagsCalls)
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
            viewModel.refresh()
            assertEquals(state, viewModel.state.value)
            viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))
            assertEquals(state, viewModel.state.value)
            assertEquals(0, target.searchCalls)
            assertEquals(0, target.tagsCalls)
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
            viewModel.refresh()
            assertEquals(state, viewModel.state.value)
            viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))
            assertEquals(state, viewModel.state.value)
            assertEquals(0, target.searchCalls)
            assertEquals(0, target.tagsCalls)
        }

    @Test
    fun `refresh reloads offset zero with same query source and replaces results while preserving old grid in flight`() =
        runBlocking {
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportedSorts = setOf(MangaSort.POPULAR, MangaSort.LATEST),
            )
            val refreshGate = CompletableDeferred<Unit>()
            var call = 0
            target.handler = { _, _ ->
                call++
                if (call == 1) {
                    MangaListPage(
                        items = listOf(
                            manga(target.id, "m1", "一"),
                            manga(target.id, "m2", "二"),
                        ),
                        hasMore = true,
                        total = 5,
                    )
                } else {
                    refreshGate.await()
                    MangaListPage(
                        items = listOf(
                            manga(target.id, "m3", "三"),
                            manga(target.id, "m3", "三"),
                            manga(target.id, "m4", "四"),
                        ),
                        hasMore = false,
                        total = 2,
                    )
                }
            }
            val (historyDao, historyRepository) = countingHistoryRepository()
            val viewModel = createViewModel(
                query = "山月",
                sourceId = target.id,
                source = target,
                searchHistoryRepository = historyRepository,
            )
            val initial = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.results.size == 2 }
            }
            assertFalse(initial.isRefreshing)
            val initialFilters = target.lastSearchFilters

            viewModel.refresh()

            val refreshing = viewModel.state.value
            assertTrue(refreshing.isRefreshing)
            assertFalse(refreshing.isLoading)
            assertFalse(refreshing.isLoadingMore)
            assertEquals(listOf("m1", "m2"), refreshing.results.map { it.id })
            assertEquals(5, refreshing.total)
            assertTrue(refreshing.hasMore)
            assertNull(refreshing.error)
            assertEquals(2, target.searchCalls)
            assertEquals(listOf(0, 0), target.searchOffsets)
            assertEquals(initialFilters, target.lastSearchFilters)

            viewModel.loadMore()
            assertEquals(2, target.searchCalls)
            assertFalse(viewModel.state.value.isLoadingMore)

            refreshGate.complete(Unit)
            val refreshed = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isRefreshing && it.results.map { manga -> manga.id } == listOf("m3", "m4")
                }
            }
            assertFalse(refreshed.isLoading)
            assertFalse(refreshed.isLoadingMore)
            assertEquals(2, refreshed.total)
            assertFalse(refreshed.hasMore)
            assertNull(refreshed.error)
            assertEquals(2, target.searchCalls)
            assertEquals(listOf(0, 0), target.searchOffsets)
            assertEquals(0, graph.source.searchCalls)
            assertEquals(initialFilters, target.lastSearchFilters)

            val history = withTimeout(5_000) {
                historyRepository.observeRecent(8).first { it.isNotEmpty() }
            }
            assertEquals(listOf("山月"), history)
            assertEquals(1, historyDao.upsertCount)
            assertEquals(listOf("山月"), historyDao.upsertedQueries)
        }

    @Test
    fun `refresh failure preserves existing results and allows later refresh or retry`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源")
        val refreshGate = CompletableDeferred<Unit>()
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
                    total = 5,
                )
                2 -> throw SourceException.Network()
                3 -> {
                    refreshGate.await()
                    MangaListPage(
                        items = listOf(
                            manga(target.id, "m3", "三"),
                            manga(target.id, "m4", "四"),
                        ),
                        hasMore = true,
                        total = 4,
                    )
                }
                else -> MangaListPage(
                    items = listOf(manga(target.id, "m5", "五")),
                    hasMore = false,
                    total = 1,
                )
            }
        }
        val (historyDao, historyRepository) = countingHistoryRepository()
        val viewModel = createViewModel(
            query = "山月",
            sourceId = target.id,
            source = target,
            searchHistoryRepository = historyRepository,
        )
        withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.size == 2 }
        }

        viewModel.refresh()

        val failed = withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.error != null }
        }
        assertFalse(failed.isLoading)
        assertFalse(failed.isLoadingMore)
        assertTrue(failed.error is SourceException.Network)
        assertTrue(failed.refreshError is SourceException.Network)
        assertEquals(failed.error, failed.refreshError)
        assertEquals(listOf("m1", "m2"), failed.results.map { it.id })
        assertEquals(5, failed.total)
        assertTrue(failed.hasMore)
        assertEquals(listOf(0, 0), target.searchOffsets)

        viewModel.refresh()
        val refreshing = viewModel.state.value
        assertTrue(refreshing.isRefreshing)
        assertNull(refreshing.refreshError)
        assertNull(refreshing.error)
        refreshGate.complete(Unit)
        val refreshed = withTimeout(5_000) {
            viewModel.state.first {
                !it.isRefreshing &&
                    it.error == null &&
                    it.results.map { manga -> manga.id } == listOf("m3", "m4")
            }
        }
        assertFalse(refreshed.isLoadingMore)
        assertNull(refreshed.refreshError)
        assertEquals(4, refreshed.total)
        assertTrue(refreshed.hasMore)

        viewModel.retry()
        val retried = withTimeout(5_000) {
            viewModel.state.first {
                !it.isLoading &&
                    !it.isRefreshing &&
                    it.error == null &&
                    it.results.map { manga -> manga.id } == listOf("m5")
            }
        }
        assertFalse(retried.isLoadingMore)
        assertNull(retried.refreshError)
        assertEquals(1, retried.total)
        assertFalse(retried.hasMore)
        assertEquals(listOf(0, 0, 0, 0), target.searchOffsets)
        val history = withTimeout(5_000) {
            historyRepository.observeRecent(8).first { it.isNotEmpty() }
        }
        assertEquals(listOf("山月"), history)
        assertEquals(1, historyDao.upsertCount)
        assertEquals(listOf("山月"), historyDao.upsertedQueries)
    }

    @Test
    fun `retry clears refresh error and reloads first page`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源")
        val retryGate = CompletableDeferred<Unit>()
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
                    total = 5,
                )
                2 -> throw SourceException.Network()
                else -> {
                    retryGate.await()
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

        viewModel.refresh()

        val failed = withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.refreshError != null }
        }
        assertTrue(failed.error is SourceException.Network)
        assertTrue(failed.refreshError is SourceException.Network)
        assertEquals(listOf("m1", "m2"), failed.results.map { it.id })
        assertEquals(5, failed.total)
        assertTrue(failed.hasMore)

        viewModel.retry()

        val reloading = viewModel.state.value
        assertTrue(reloading.isLoading)
        assertFalse(reloading.isRefreshing)
        assertFalse(reloading.isLoadingMore)
        assertTrue(reloading.results.isEmpty())
        assertNull(reloading.total)
        assertFalse(reloading.hasMore)
        assertNull(reloading.error)
        assertNull(reloading.refreshError)

        retryGate.complete(Unit)
        val retried = withTimeout(5_000) {
            viewModel.state.first {
                !it.isLoading &&
                    !it.isRefreshing &&
                    it.error == null &&
                    it.results.map { manga -> manga.id } == listOf("m3")
            }
        }
        assertNull(retried.error)
        assertNull(retried.refreshError)
        assertEquals(1, retried.total)
        assertFalse(retried.hasMore)
        assertEquals(listOf(0, 0, 0), target.searchOffsets)
    }

    @Test
    fun `refresh cancels and invalidates in-flight load more so stale page cannot overwrite`() =
        runBlocking {
            val target = RecordingSource(id = "target", name = "目标内容源")
            val loadMoreGate = CompletableDeferred<Unit>()
            val staleLoadMoreReturned = CompletableDeferred<Unit>()
            var call = 0
            target.handler = { _, offset ->
                call++
                when {
                    call == 1 -> MangaListPage(
                        items = listOf(
                            manga(target.id, "m1", "一"),
                            manga(target.id, "m2", "二"),
                        ),
                        hasMore = true,
                        total = 5,
                    )
                    offset == 2 -> {
                        try {
                            loadMoreGate.await()
                        } catch (ignored: CancellationException) {
                            // Simulate a source that still returns its stale page after cancellation.
                        }
                        staleLoadMoreReturned.complete(Unit)
                        MangaListPage(
                            items = listOf(manga(target.id, "m3", "三")),
                            hasMore = false,
                            total = 5,
                        )
                    }
                    else -> MangaListPage(
                        items = listOf(
                            manga(target.id, "m4", "四"),
                            manga(target.id, "m5", "五"),
                        ),
                        hasMore = false,
                        total = 2,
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

            viewModel.refresh()

            val refreshed = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isRefreshing &&
                        !it.isLoadingMore &&
                        it.results.map { manga -> manga.id } == listOf("m4", "m5")
                }
            }
            loadMoreGate.complete(Unit)
            withTimeout(5_000) { staleLoadMoreReturned.await() }
            assertEquals(listOf("m4", "m5"), viewModel.state.value.results.map { it.id })
            assertFalse(refreshed.isLoadingMore)
            assertFalse(refreshed.isRefreshing)
            assertEquals(2, refreshed.total)
            assertFalse(refreshed.hasMore)
            assertNull(refreshed.error)
            assertEquals(listOf(0, 2, 0), target.searchOffsets)
        }

    @Test
    fun `refresh is ignored while initial load or another refresh is in flight`() = runBlocking {
        val target = RecordingSource(id = "target", name = "目标内容源")
        val initialGate = CompletableDeferred<Unit>()
        val refreshGate = CompletableDeferred<Unit>()
        var call = 0
        target.handler = { _, _ ->
            call++
            when (call) {
                1 -> {
                    initialGate.await()
                    MangaListPage(
                        items = listOf(manga(target.id, "m1", "一")),
                        hasMore = false,
                        total = 1,
                    )
                }
                2 -> {
                    refreshGate.await()
                    MangaListPage(
                        items = listOf(manga(target.id, "m2", "二")),
                        hasMore = false,
                        total = 1,
                    )
                }
                else -> MangaListPage(
                    items = listOf(manga(target.id, "m3", "三")),
                    hasMore = false,
                    total = 1,
                )
            }
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
        assertTrue(viewModel.state.value.isLoading)

        viewModel.refresh()
        assertTrue(viewModel.state.value.isLoading)
        assertFalse(viewModel.state.value.isRefreshing)
        assertEquals(1, target.searchCalls)
        assertEquals(listOf(0), target.searchOffsets)

        initialGate.complete(Unit)
        withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.map { manga -> manga.id } == listOf("m1") }
        }

        viewModel.refresh()
        assertTrue(viewModel.state.value.isRefreshing)
        assertEquals(2, target.searchCalls)

        viewModel.refresh()
        viewModel.refresh()
        assertTrue(viewModel.state.value.isRefreshing)
        assertEquals(2, target.searchCalls)
        assertEquals(listOf(0, 0), target.searchOffsets)

        refreshGate.complete(Unit)
        val refreshed = withTimeout(5_000) {
            viewModel.state.first {
                !it.isRefreshing && it.results.map { manga -> manga.id } == listOf("m2")
            }
        }
        assertNull(refreshed.error)
        assertEquals(2, target.searchCalls)
    }

    @Test
    fun `refresh from initial error retries offset zero without recording history again`() =
        runBlocking {
            val target = RecordingSource(id = "target", name = "目标内容源")
            val refreshGate = CompletableDeferred<Unit>()
            var call = 0
            target.handler = { _, _ ->
                call++
                if (call == 1) throw SourceException.Network()
                refreshGate.await()
                MangaListPage(
                    items = listOf(manga(target.id, "m1", "山月记")),
                    hasMore = false,
                    total = 1,
                )
            }
            val (historyDao, historyRepository) = countingHistoryRepository()
            val viewModel = createViewModel(
                query = "山月",
                sourceId = target.id,
                source = target,
                searchHistoryRepository = historyRepository,
            )
            val failed = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.error != null }
            }
            assertTrue(failed.error is SourceException.Network)
            assertNull(failed.refreshError)
            assertTrue(failed.results.isEmpty())
            assertNull(failed.total)
            assertFalse(failed.isRefreshing)

            viewModel.refresh()

            val refreshing = viewModel.state.value
            assertTrue(refreshing.isRefreshing)
            assertFalse(refreshing.isLoading)
            assertFalse(refreshing.isLoadingMore)
            assertTrue(refreshing.results.isEmpty())
            assertTrue(refreshing.error is SourceException.Network)
            assertNull(refreshing.refreshError)
            assertEquals(listOf(0, 0), target.searchOffsets)

            refreshGate.complete(Unit)
            val refreshed = withTimeout(5_000) {
                viewModel.state.first { !it.isRefreshing && it.error == null && it.results.isNotEmpty() }
            }
            assertFalse(refreshed.isLoading)
            assertFalse(refreshed.isLoadingMore)
            assertEquals(listOf("m1"), refreshed.results.map { it.id })
            assertEquals(1, refreshed.total)
            assertFalse(refreshed.hasMore)
            assertEquals(listOf(0, 0), target.searchOffsets)
            assertEquals(2, target.searchCalls)

            val history = withTimeout(5_000) {
                historyRepository.observeRecent(8).first { it.isNotEmpty() }
            }
            assertEquals(listOf("山月"), history)
            assertEquals(1, historyDao.upsertCount)
            assertEquals(listOf("山月"), historyDao.upsertedQueries)
        }

    @Test
    fun `initial state exposes resolved capabilities and keeps default filter count zero`() =
        runBlocking {
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportedSorts = setOf(MangaSort.POPULAR, MangaSort.RELEVANCE),
                supportsStatusFilter = false,
                supportsStatusWithQuery = false,
                supportsTagFilter = false,
                supportsTagWithQuery = false,
                supportsMultiTagFilter = false,
            )
            target.handler = { _, _ ->
                MangaListPage(items = emptyList(), hasMore = false, total = 0)
            }
            val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)

            val state = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading }
            }

            assertEquals(setOf(MangaSort.POPULAR, MangaSort.RELEVANCE), state.supportedSorts)
            assertTrue(state.supportsSortFilter)
            assertFalse(state.supportsStatusFilter)
            assertFalse(state.supportsStatusWithQuery)
            assertFalse(state.supportsTagFilter)
            assertFalse(state.supportsTagWithQuery)
            assertFalse(state.supportsMultiTagFilter)
            assertEquals(
                SearchFilters(query = "山月", sort = MangaSort.RELEVANCE),
                state.filters,
            )
            assertEquals(0, state.activeFilterCount)
            assertEquals(
                SearchFilters(query = "山月", sort = MangaSort.RELEVANCE),
                target.lastSearchFilters,
            )
            assertEquals(0, target.tagsCalls)
            assertTrue(state.tags.isEmpty())
        }

    @Test
    fun `apply filters reloads with chosen sort and refresh and load more preserve filters`() =
        runBlocking {
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportedSorts = setOf(
                    MangaSort.RELEVANCE,
                    MangaSort.POPULAR,
                    MangaSort.LATEST,
                ),
            )
            val (historyDao, historyRepository) = countingHistoryRepository()
            val filterGate = CompletableDeferred<Unit>()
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
                        total = 5,
                    )
                    2 -> {
                        assertEquals(0, offset)
                        filterGate.await()
                        MangaListPage(
                            items = listOf(
                                manga(target.id, "m3", "三"),
                                manga(target.id, "m4", "四"),
                            ),
                            hasMore = true,
                            total = 4,
                        )
                    }
                    3 -> {
                        assertEquals(0, offset)
                        MangaListPage(
                            items = listOf(
                                manga(target.id, "m5", "五"),
                                manga(target.id, "m6", "六"),
                            ),
                            hasMore = true,
                            total = 3,
                        )
                    }
                    else -> {
                        assertEquals(2, offset)
                        MangaListPage(
                            items = listOf(manga(target.id, "m7", "七")),
                            hasMore = false,
                            total = 3,
                        )
                    }
                }
            }
            val viewModel = createViewModel(
                query = "山月",
                sourceId = target.id,
                source = target,
                searchHistoryRepository = historyRepository,
            )
            val initial = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.results.size == 2 }
            }
            assertEquals(
                SearchFilters(query = "山月", sort = MangaSort.RELEVANCE),
                initial.filters,
            )
            assertEquals(0, initial.activeFilterCount)
            assertEquals(1, target.searchCalls)

            viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))

            val expectedFilters = SearchFilters(query = "山月", sort = MangaSort.LATEST)
            val loading = viewModel.state.value
            assertEquals(expectedFilters, loading.filters)
            assertEquals(1, loading.activeFilterCount)
            assertTrue(loading.isLoading)
            assertFalse(loading.isLoadingMore)
            assertFalse(loading.isRefreshing)
            assertTrue(loading.results.isEmpty())
            assertNull(loading.total)
            assertFalse(loading.hasMore)
            assertNull(loading.error)
            assertEquals(2, target.searchCalls)
            assertEquals(listOf(0, 0), target.searchOffsets)
            assertEquals(expectedFilters, target.lastSearchFilters)

            filterGate.complete(Unit)
            val filtered = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isLoading && it.results.map { manga -> manga.id } == listOf("m3", "m4")
                }
            }
            assertEquals(expectedFilters, filtered.filters)
            assertEquals(1, filtered.activeFilterCount)
            assertEquals(4, filtered.total)
            assertTrue(filtered.hasMore)

            viewModel.refresh()
            val refreshed = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isRefreshing &&
                        !it.isLoading &&
                        it.results.map { manga -> manga.id } == listOf("m5", "m6")
                }
            }
            assertEquals(expectedFilters, refreshed.filters)
            assertEquals(listOf(0, 0, 0), target.searchOffsets)
            assertEquals(expectedFilters, target.lastSearchFilters)
            assertTrue(refreshed.hasMore)

            viewModel.loadMore()
            val loadedMore = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isLoadingMore &&
                        it.results.map { manga -> manga.id } == listOf("m5", "m6", "m7")
                }
            }
            assertEquals(expectedFilters, loadedMore.filters)
            assertEquals(listOf(0, 0, 0, 2), target.searchOffsets)
            assertEquals(expectedFilters, target.lastSearchFilters)
            assertEquals(4, target.searchCalls)

            val history = withTimeout(5_000) {
                historyRepository.observeRecent(8).first { it.isNotEmpty() }
            }
            assertEquals(listOf("山月"), history)
            assertEquals(1, historyDao.upsertCount)
            assertEquals(listOf("山月"), historyDao.upsertedQueries)
        }

    @Test
    fun `apply filters normalizes unsupported status tags and sort and skips redundant reload`() =
        runBlocking {
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportedSorts = setOf(MangaSort.POPULAR, MangaSort.LATEST),
                supportsStatusFilter = true,
                supportsStatusWithQuery = false,
                supportsTagFilter = false,
                supportsTagWithQuery = true,
                supportsMultiTagFilter = false,
            )
            target.handler = { _, _ ->
                MangaListPage(
                    items = listOf(manga(target.id, "m1", "一")),
                    hasMore = false,
                    total = 1,
                )
            }
            val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
            val initial = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading }
            }
            assertEquals(
                SearchFilters(query = "山月", sort = MangaSort.POPULAR),
                initial.filters,
            )
            assertEquals(0, initial.activeFilterCount)
            assertEquals(1, target.searchCalls)

            viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))
            val latest = withTimeout(5_000) {
                viewModel.state.first { it.filters.sort == MangaSort.LATEST && !it.isLoading }
            }
            assertEquals(1, latest.activeFilterCount)
            assertEquals(
                SearchFilters(query = "山月", sort = MangaSort.LATEST),
                target.lastSearchFilters,
            )
            assertEquals(2, target.searchCalls)

            viewModel.applyFilters(
                SearchFilters(
                    query = "ignored",
                    tagIds = setOf("t1", "t2"),
                    statuses = setOf(PublicationStatus.ONGOING),
                    sort = MangaSort.TITLE,
                ),
            )

            val expected = SearchFilters(query = "山月", sort = MangaSort.POPULAR)
            val normalized = withTimeout(5_000) {
                viewModel.state.first { it.filters == expected && !it.isLoading }
            }
            assertEquals(expected, normalized.filters)
            assertTrue(normalized.filters.tagIds.isEmpty())
            assertTrue(normalized.filters.statuses.isEmpty())
            assertEquals(0, normalized.activeFilterCount)
            assertEquals(3, target.searchCalls)
            assertEquals(listOf(0, 0, 0), target.searchOffsets)
            assertEquals(expected, target.lastSearchFilters)

            val beforeNoop = viewModel.state.value
            viewModel.applyFilters(
                SearchFilters(
                    query = "another",
                    tagIds = setOf("x"),
                    statuses = setOf(PublicationStatus.COMPLETED),
                    sort = MangaSort.TITLE,
                ),
            )
            viewModel.applyFilters(SearchFilters(query = "山月", sort = MangaSort.POPULAR))
            assertEquals(3, target.searchCalls)
            assertEquals(listOf(0, 0, 0), target.searchOffsets)
            assertEquals(beforeNoop, viewModel.state.value)
        }

    @Test
    fun `apply filters clears unsupported status and tag with query filters`() = runBlocking {
        val target = RecordingSource(
            id = "target",
            name = "目标内容源",
            supportedSorts = setOf(MangaSort.POPULAR, MangaSort.LATEST),
            supportsStatusFilter = false,
            supportsStatusWithQuery = true,
            supportsTagFilter = true,
            supportsTagWithQuery = false,
            supportsMultiTagFilter = false,
        )
        target.handler = { _, _ ->
            MangaListPage(
                items = listOf(manga(target.id, "m1", "一")),
                hasMore = false,
                total = 1,
            )
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
        withTimeout(5_000) { viewModel.state.first { !it.isLoading } }

        viewModel.applyFilters(SearchFilters(sort = MangaSort.LATEST))
        withTimeout(5_000) {
            viewModel.state.first { it.filters.sort == MangaSort.LATEST && !it.isLoading }
        }

        viewModel.applyFilters(
            SearchFilters(
                tagIds = setOf("t1", "t2"),
                statuses = setOf(PublicationStatus.ONGOING),
                sort = MangaSort.TITLE,
            ),
        )

        val expected = SearchFilters(query = "山月", sort = MangaSort.POPULAR)
        val filtered = withTimeout(5_000) {
            viewModel.state.first { it.filters == expected && !it.isLoading }
        }
        assertEquals(0, filtered.activeFilterCount)
        assertEquals(expected, target.lastSearchFilters)
        assertEquals(3, target.searchCalls)
        assertEquals(0, target.tagsCalls)
    }

    @Test
    fun `apply filters keeps only first tag when source does not support multi tag filtering`() =
        runBlocking {
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportedSorts = setOf(MangaSort.POPULAR, MangaSort.LATEST),
                supportsTagFilter = true,
                supportsTagWithQuery = true,
                supportsMultiTagFilter = false,
            )
            target.handler = { _, _ ->
                MangaListPage(
                    items = listOf(manga(target.id, "m1", "一")),
                    hasMore = false,
                    total = 1,
                )
            }
            val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
            withTimeout(5_000) { viewModel.state.first { !it.isLoading } }

            viewModel.applyFilters(
                SearchFilters(
                    tagIds = linkedSetOf("t1", "t2", "t3"),
                    statuses = linkedSetOf(
                        PublicationStatus.ONGOING,
                        PublicationStatus.COMPLETED,
                    ),
                    sort = MangaSort.LATEST,
                ),
            )

            val expected = SearchFilters(
                query = "山月",
                tagIds = setOf("t1"),
                statuses = setOf(
                    PublicationStatus.ONGOING,
                    PublicationStatus.COMPLETED,
                ),
                sort = MangaSort.LATEST,
            )
            val filtered = withTimeout(5_000) {
                viewModel.state.first { it.filters == expected && !it.isLoading }
            }
            assertEquals(expected, filtered.filters)
            assertEquals(setOf("t1"), filtered.filters.tagIds)
            assertEquals(4, filtered.activeFilterCount)
            assertEquals(expected, target.lastSearchFilters)
        }

    @Test
    fun `tags load for source that supports tag filtering with a query and feed the filter sheet state`() =
        runBlocking {
            val sourceTags = listOf(
                SourceTag("fantasy", "奇幻", "题材"),
                SourceTag("mystery", "悬疑", "题材"),
            )
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportsTagFilter = true,
                supportsTagWithQuery = true,
                sourceTags = sourceTags,
            )
            target.handler = { _, _ ->
                MangaListPage(
                    items = listOf(manga(target.id, "m1", "一")),
                    hasMore = false,
                    total = 1,
                )
            }
            val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)

            val state = withTimeout(5_000) {
                viewModel.state.first {
                    !it.isLoading && it.tags == sourceTags && it.results.isNotEmpty()
                }
            }

            assertEquals(sourceTags, state.tags)
            assertEquals(1, target.tagsCalls)
            assertTrue(state.supportsTagFilter)
            assertTrue(state.supportsTagWithQuery)
            assertEquals("山月", state.filters.query)
            assertEquals(0, state.activeFilterCount)
        }

    @Test
    fun `tag loading does not block initial search`() = runBlocking {
        val tagsGate = CompletableDeferred<Unit>()
        val sourceTags = listOf(SourceTag("fantasy", "奇幻", "题材"))
        val target = RecordingSource(
            id = "target",
            name = "目标内容源",
            supportsTagFilter = true,
            supportsTagWithQuery = true,
        )
        target.tagsHandler = {
            tagsGate.await()
            sourceTags
        }
        target.handler = { _, _ ->
            MangaListPage(
                items = listOf(manga(target.id, "m1", "一")),
                hasMore = false,
                total = 1,
            )
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)

        val resultsOnly = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.isNotEmpty() }
        }
        assertEquals(listOf("m1"), resultsOnly.results.map { it.id })
        assertTrue(resultsOnly.tags.isEmpty())
        assertEquals(1, target.tagsCalls)
        viewModel.ensureTagsLoaded()
        viewModel.ensureTagsLoaded()
        assertEquals(1, target.tagsCalls)

        tagsGate.complete(Unit)
        val withTags = withTimeout(5_000) {
            viewModel.state.first { it.tags == sourceTags }
        }
        assertEquals(sourceTags, withTags.tags)
        viewModel.ensureTagsLoaded()
        assertEquals(1, target.tagsCalls)
    }

    @Test
    fun `tag loading failure leaves tags empty without breaking search`() = runBlocking {
        val target = RecordingSource(
            id = "target",
            name = "目标内容源",
            supportsTagFilter = true,
            supportsTagWithQuery = true,
        )
        target.tagsHandler = { throw SourceException.Network() }
        target.handler = { _, _ ->
            MangaListPage(
                items = listOf(manga(target.id, "m1", "一")),
                hasMore = false,
                total = 1,
            )
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.isNotEmpty() }
        }

        assertEquals(1, target.tagsCalls)
        assertTrue(state.tags.isEmpty())
        assertNull(state.error)
        assertEquals(listOf("m1"), state.results.map { it.id })
    }

    @Test
    fun `ensure tags loaded retries after failure and does not duplicate once loaded`() =
        runBlocking {
            val sourceTags = listOf(SourceTag("fantasy", "奇幻", "题材"))
            val target = RecordingSource(
                id = "target",
                name = "目标内容源",
                supportsTagFilter = true,
                supportsTagWithQuery = true,
            )
            target.tagsHandler = { throw SourceException.Network() }
            target.handler = { _, _ ->
                MangaListPage(
                    items = listOf(manga(target.id, "m1", "一")),
                    hasMore = false,
                    total = 1,
                )
            }
            val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)

            val failed = withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.results.isNotEmpty() }
            }
            assertEquals(1, target.tagsCalls)
            assertTrue(failed.tags.isEmpty())
            assertNull(failed.error)

            target.tagsHandler = { sourceTags }
            viewModel.ensureTagsLoaded()

            val loaded = withTimeout(5_000) {
                viewModel.state.first { it.tags == sourceTags }
            }
            assertEquals(sourceTags, loaded.tags)
            assertEquals(2, target.tagsCalls)

            viewModel.ensureTagsLoaded()
            viewModel.ensureTagsLoaded()
            assertEquals(2, target.tagsCalls)
            assertEquals(sourceTags, viewModel.state.value.tags)
        }

    @Test
    fun `refresh retries failed tag loading without duplicating once loaded`() = runBlocking {
        val sourceTags = listOf(SourceTag("fantasy", "奇幻", "题材"))
        val target = RecordingSource(
            id = "target",
            name = "目标内容源",
            supportsTagFilter = true,
            supportsTagWithQuery = true,
        )
        target.tagsHandler = { throw SourceException.Network() }
        target.handler = { _, _ ->
            MangaListPage(
                items = listOf(manga(target.id, "m1", "一")),
                hasMore = false,
                total = 1,
            )
        }
        val viewModel = createViewModel(query = "山月", sourceId = target.id, source = target)
        withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.results.isNotEmpty() }
        }
        assertEquals(1, target.tagsCalls)
        assertTrue(viewModel.state.value.tags.isEmpty())

        target.tagsHandler = { sourceTags }
        viewModel.refresh()

        val recovered = withTimeout(5_000) {
            viewModel.state.first {
                !it.isRefreshing && it.tags == sourceTags && it.error == null
            }
        }
        assertEquals(sourceTags, recovered.tags)
        assertEquals(2, target.tagsCalls)

        viewModel.ensureTagsLoaded()
        viewModel.refresh()
        withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.error == null }
        }
        assertEquals(2, target.tagsCalls)
        assertEquals(sourceTags, viewModel.state.value.tags)
    }

    @Test
    fun `tags are not loaded when source tag filter or tag with query is unsupported`() =
        runBlocking {
            val noTagSupport = RecordingSource(
                id = "no-tags",
                name = "不支持标签",
                supportsTagFilter = false,
                supportsTagWithQuery = true,
                sourceTags = listOf(SourceTag("t1", "奇幻", "题材")),
            )
            val noTagWithQuery = RecordingSource(
                id = "no-tags-with-query",
                name = "不支持关键词加标签",
                supportsTagFilter = true,
                supportsTagWithQuery = false,
                sourceTags = listOf(SourceTag("t2", "悬疑", "题材")),
            )

            val viewModelNoTag = createViewModel(
                query = "山月",
                sourceId = noTagSupport.id,
                source = noTagSupport,
            )
            withTimeout(5_000) { viewModelNoTag.state.first { !it.isLoading } }
            viewModelNoTag.ensureTagsLoaded()
            assertEquals(0, noTagSupport.tagsCalls)
            assertTrue(viewModelNoTag.state.value.tags.isEmpty())

            val viewModelNoTagWithQuery = createViewModel(
                query = "山月",
                sourceId = noTagWithQuery.id,
                source = noTagWithQuery,
            )
            withTimeout(5_000) { viewModelNoTagWithQuery.state.first { !it.isLoading } }
            viewModelNoTagWithQuery.ensureTagsLoaded()
            assertEquals(0, noTagWithQuery.tagsCalls)
            assertTrue(viewModelNoTagWithQuery.state.value.tags.isEmpty())
        }
}

private fun manga(sourceId: String, id: String, title: String): Manga =
    Manga(sourceId = sourceId, id = id, title = title)

private class RecordingSource(
    override val id: String,
    override val name: String = "Source $id",
    override val supportedSorts: Set<MangaSort> = MangaSort.entries.toSet(),
    override val supportsStatusFilter: Boolean = true,
    override val supportsStatusWithQuery: Boolean = true,
    override val supportsTagFilter: Boolean = true,
    override val supportsTagWithQuery: Boolean = true,
    override val supportsMultiTagFilter: Boolean = true,
    private val sourceTags: List<SourceTag> = emptyList(),
) : ComicSource {
    override val description: String = "Recording source for search result tests"
    override val websiteUrl: String = "https://example.invalid/$id"
    override val supportsLatest: Boolean = true

    var handler: suspend (SearchFilters, Int) -> MangaListPage =
        { _, _ -> MangaListPage(emptyList(), hasMore = false, total = 0) }
    var tagsHandler: (suspend () -> List<SourceTag>)? = null
    var searchCalls = 0
    val searchOffsets = mutableListOf<Int>()
    var lastSearchFilters: SearchFilters? = null
    var tagsCalls = 0
        private set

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

    override suspend fun tags(): List<SourceTag> {
        tagsCalls++
        return tagsHandler?.invoke() ?: sourceTags
    }
}

private class CountingSearchHistoryDao(
    private val delegate: SearchHistoryDao,
) : SearchHistoryDao {
    var upsertCount = 0
        private set
    val upsertedQueries = mutableListOf<String>()

    override fun observeRecent(limit: Int) = delegate.observeRecent(limit)

    override suspend fun upsert(entity: SearchHistoryEntity) {
        upsertCount++
        upsertedQueries += entity.query
        delegate.upsert(entity)
    }

    override suspend fun delete(query: String) = delegate.delete(query)

    override suspend fun clear() = delegate.clear()

    override suspend fun trim() = delegate.trim()
}
