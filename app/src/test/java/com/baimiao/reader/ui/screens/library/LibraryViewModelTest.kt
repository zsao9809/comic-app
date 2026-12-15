package com.baimiao.reader.ui.screens.library

import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.TestGraph
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.channels.Channel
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

    @Test
    fun `recent reading sorts by progress time with unread last and added sorts by added time`() = runBlocking {
            var now = 1_000L
            val local = TestGraph(TimeProvider { now })
            try {
                val first = local.source.mangaList.first()
                val second = local.source.mangaList.last()
                val unread = first.copy(id = "m3", title = "新加入未读")
                val firstChapter = local.source.chapterList.first()
                val secondChapter = firstChapter.copy(id = "m2-c1", mangaId = second.id)
                now = 1_000L
                local.libraryRepository.add(first)
                now = 2_000L
                local.libraryRepository.add(second)
                now = 2_500L
                local.readingRepository.saveProgress(second, secondChapter, pageIndex = 0, pageCount = 3)
                now = 3_000L
                local.readingRepository.saveProgress(first, firstChapter, pageIndex = 1, pageCount = 3)
                now = 4_000L
                local.libraryRepository.add(unread)
                val viewModel = local.track(
                    LibraryViewModel(
                        libraryRepository = local.libraryRepository,
                        catalogRepository = local.catalogRepository,
                    ),
                )
                withTimeout(5_000) {
                    viewModel.state.first { !it.isLoading && it.allItems.size == 3 }
                }

                assertEquals(
                    listOf(first.id, second.id, unread.id),
                    viewModel.state.value.items.map { it.manga.id },
                )

                viewModel.setSort(LibrarySort.ADDED)
                assertEquals(
                    listOf(unread.id, second.id, first.id),
                    viewModel.state.value.items.map { it.manga.id },
                )
            } finally {
                local.close()
            }
        }

    @Test
    fun `update check is single entry bounded concurrency and cancellable`() = runBlocking {
        val (source, viewModel) = prepareSlowUpdate(6)

        viewModel.checkForUpdates()
        viewModel.checkForUpdates()
        withTimeout(5_000) {
            viewModel.state.first {
                it.isRefreshing && it.refreshTotal == 6 && source.started.get() == 3
            }
        }
        val running = viewModel.state.value
        assertEquals(0, running.refreshCompleted)
        assertEquals(6, running.refreshTotal)
        assertEquals(UPDATE_CHECK_CONCURRENCY, source.maxActive.get())
        assertEquals(3, source.started.get())

        viewModel.cancelCheckForUpdates()

        val cancelled = withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.notice != null }
        }
        assertTrue(cancelled.notice.orEmpty().contains("取消"))
    }

    @Test
    fun `update check reports progress x of y and limits concurrent fetches`() = runBlocking {
        val (source, viewModel) = prepareSlowUpdate(6)

        viewModel.checkForUpdates()
        withTimeout(5_000) {
            viewModel.state.first { it.isRefreshing && source.started.get() == 3 }
        }
        source.release(3)
        val halfway = withTimeout(5_000) {
            viewModel.state.first { it.refreshCompleted == 3 && it.refreshTotal == 6 }
        }
        assertTrue(halfway.isRefreshing)
        assertEquals(UPDATE_CHECK_CONCURRENCY, source.maxActive.get())

        source.release(3)
        val done = withTimeout(5_000) {
            viewModel.state.first { !it.isRefreshing && it.notice == "书架已是最新" }
        }
        assertEquals(6, done.refreshCompleted)
        assertEquals(6, done.refreshTotal)
        assertEquals(6, source.started.get())
        assertTrue(source.maxActive.get() <= UPDATE_CHECK_CONCURRENCY)
    }

    private suspend fun prepareSlowUpdate(count: Int): Pair<GatedUpdateSource, LibraryViewModel> {
        graph.libraryRepository.remove("fake", "m1")
        graph.libraryRepository.remove("fake", "m2")
        val items = (1..count).map { index ->
            graph.source.mangaList.first().copy(
                sourceId = "gated",
                id = "g$index",
                title = "Gated $index",
            )
        }
        items.forEach { graph.libraryRepository.add(it) }
        val source = GatedUpdateSource(items.associateBy { it.id })
        val viewModel = graph.track(
            LibraryViewModel(
                libraryRepository = graph.libraryRepository,
                catalogRepository = CatalogRepository(SourceRegistry(listOf(source))),
            ),
        )
        withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.allItems.size == count }
        }
        return source to viewModel
    }
}

private class GatedUpdateSource(
    private val mangaById: Map<String, Manga>,
) : ComicSource {
    override val id: String = "gated"
    override val name: String = "Gated source"
    override val description: String = "Gated update test source"
    override val websiteUrl: String = "https://example.invalid"
    override val supportsLatest: Boolean = true
    private val permits = Channel<Unit>(Channel.UNLIMITED)
    val started = AtomicInteger(0)
    val active = AtomicInteger(0)
    val maxActive = AtomicInteger(0)

    fun release(count: Int) {
        repeat(count) { permits.trySend(Unit) }
    }

    override suspend fun manga(mangaId: String): Manga {
        val current = active.incrementAndGet()
        maxActive.updateAndGet { maxOf(it, current) }
        started.incrementAndGet()
        try {
            permits.receive()
        } finally {
            active.decrementAndGet()
        }
        return mangaById.getValue(mangaId)
    }

    override suspend fun popular(limit: Int, offset: Int): MangaListPage = error("unused")

    override suspend fun latest(limit: Int, offset: Int): MangaListPage = error("unused")

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage = error("unused")

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage = error("unused")

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = error("unused")

    override suspend fun tags(): List<SourceTag> = error("unused")
}
