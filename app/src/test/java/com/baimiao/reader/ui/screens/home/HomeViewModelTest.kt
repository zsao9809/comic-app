package com.baimiao.reader.ui.screens.home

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
import kotlinx.coroutines.CompletableDeferred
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

    @Test
    fun `shuffle recommendations randomizes featured without network and keeps it out of sections`() = runBlocking {
        val viewModel = createViewModel()

        val initial = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.sections.isNotEmpty() && it.featured != null }
        }
        val firstFeatured = initial.featured!!
        val callsBefore = graph.source.popularCalls + graph.source.latestCalls
        assertTrue(initial.canShuffleRecommendations)

        viewModel.shuffleRecommendations()

        val shuffled = withTimeout(5_000) {
            viewModel.state.first { it.featured != null && it.featured?.key != firstFeatured.key }
        }
        assertEquals(callsBefore, graph.source.popularCalls + graph.source.latestCalls)
        assertTrue(
            shuffled.sections.all { section ->
                section.items.none { it.key == shuffled.featured!!.key }
            },
        )
    }

    @Test
    fun `changing active source clears old catalogue before showing new source`() = runBlocking {
        val other = GatedSource("other")
        val catalog = CatalogRepository(SourceRegistry(listOf(graph.source, other)))
        val viewModel = graph.track(
            HomeViewModel(
                catalogRepository = catalog,
                libraryRepository = graph.libraryRepository,
                readingRepository = graph.readingRepository,
                settingsRepository = graph.settingsRepository,
            ),
        )
        try {
            withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.sections.isNotEmpty() }
            }

            other.block()
            graph.settingsRepository.setActiveSource(other.id)
            val switching = withTimeout(5_000) {
                viewModel.state.first {
                    it.sourceId == other.id && it.isLoading && it.sections.isEmpty()
                }
            }
            assertEquals(null, switching.featured)
            assertTrue(switching.sections.isEmpty())
        } finally {
            other.release()
        }
    }

    @Test
    fun `rapid refresh restarts leave isRefreshing false for the latest request`() = runBlocking {
        val gated = GatedSource("gated")
        val catalog = CatalogRepository(SourceRegistry(listOf(gated)))
        graph.settingsRepository.setActiveSource(gated.id)
        val viewModel = graph.track(
            HomeViewModel(
                catalogRepository = catalog,
                libraryRepository = graph.libraryRepository,
                readingRepository = graph.readingRepository,
                settingsRepository = graph.settingsRepository,
            ),
        )
        try {
            withTimeout(5_000) {
                viewModel.state.first { !it.isLoading && it.featured != null }
            }

            gated.block()
            viewModel.refresh()
            withTimeout(5_000) { viewModel.state.first { it.isRefreshing } }

            viewModel.refresh()
            gated.releaseAndUnblock()
            val settled = withTimeout(5_000) {
                viewModel.state.first { !it.isRefreshing && !it.isLoading && it.error == null }
            }
            assertEquals(false, settled.isRefreshing)
            assertNotNull(settled.featured)
        } finally {
            gated.releaseAndUnblock()
        }
    }

    @Test
    fun `items already read up to latest chapter are omitted from update feed`() = runBlocking {
        val manga = graph.source.mangaList.first()
        val chapter = graph.source.chapterList.first().copy(title = manga.latestChapter.orEmpty())
        graph.libraryRepository.add(manga)
        graph.readingRepository.saveProgress(manga, chapter, pageIndex = 0, pageCount = 3)
        val viewModel = createViewModel()

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.isLoading && it.sections.isNotEmpty() }
        }
        assertTrue(state.updates.isEmpty())
    }

    private class GatedSource(override val id: String) : ComicSource {
        override val name: String = "Gated $id"
        override val description: String = "Gated test source"
        override val websiteUrl: String = "https://example.invalid/$id"
        override val supportsLatest: Boolean = true

        @Volatile
        private var gate: CompletableDeferred<Unit>? = null

        private val items = listOf(
            Manga(sourceId = id, id = "g1", title = "门后", latestChapter = "第 2 话"),
            Manga(sourceId = id, id = "g2", title = "门内", latestChapter = "第 1 话"),
        )

        fun block() {
            gate = CompletableDeferred()
        }

        fun release() {
            gate?.complete(Unit)
            gate = null
        }

        fun releaseAndUnblock() {
            release()
        }

        override suspend fun popular(limit: Int, offset: Int): MangaListPage {
            gate?.await()
            return MangaListPage(items.drop(offset).take(limit), hasMore = false, total = items.size)
        }

        override suspend fun latest(limit: Int, offset: Int): MangaListPage {
            gate?.await()
            return MangaListPage(items.reversed().drop(offset).take(limit), hasMore = false, total = items.size)
        }

        override suspend fun search(
            filters: SearchFilters,
            limit: Int,
            offset: Int,
        ): MangaListPage = MangaListPage(emptyList(), hasMore = false, total = 0)

        override suspend fun manga(mangaId: String): Manga = items.first()

        override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage =
            ChapterListPage(emptyList(), hasMore = false, total = 0)

        override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = emptyList()

        override suspend fun tags(): List<SourceTag> = emptyList()
    }
}
