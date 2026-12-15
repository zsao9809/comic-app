package com.baimiao.reader.ui.screens.details

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.core.model.toUserMessage
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.LibraryRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.source.ComicSource
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakeComicSource
import com.baimiao.reader.testutil.FakePreferencesStore
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.ui.navigation.Destinations
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.Timeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DetailsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    @Test
    fun `continue reading advances to next unread chapter after completed history`() = runBlocking {
        val source = FakeComicSource()
        val harness = DetailsHarness(source)
        try {
            val manga = source.mangaList.first()
            val firstChapter = source.chapterList.first()
            harness.readingRepository.saveProgress(manga, firstChapter, pageIndex = 2, pageCount = 3)
            val viewModel = harness.createViewModel(source.id, manga.id)

            val state = withTimeout(5_000) {
                viewModel.state.first {
                    it.manga != null &&
                        it.chapters.size == source.chapterList.size &&
                        it.history != null &&
                        it.readStates[firstChapter.id]?.completed == true &&
                        it.continueChapter?.id == "m1-c2"
                }
            }

            assertEquals("m1-c2", state.continueChapter?.id)
            assertEquals(0, state.continuePage)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `continue reading falls back to history chapter when no unread chapter remains`() = runBlocking {
        val source = FakeComicSource()
        val harness = DetailsHarness(source)
        try {
            val manga = source.mangaList.first()
            harness.readingRepository.markCompleted(manga, source.chapterList)
            val lastChapter = source.chapterList.last()
            harness.readingRepository.saveProgress(manga, lastChapter, pageIndex = 2, pageCount = 3)
            val viewModel = harness.createViewModel(source.id, manga.id)

            val state = withTimeout(5_000) {
                viewModel.state.first {
                    it.manga != null &&
                        it.chapters.size == source.chapterList.size &&
                        it.history != null &&
                        it.readStates.size == source.chapterList.size &&
                        it.continueChapter?.id == lastChapter.id &&
                        it.continuePage == 0
                }
            }

            assertEquals(lastChapter.id, state.continueChapter?.id)
            assertEquals(0, state.continuePage)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `chapter retry resumes automatic loading of all remaining pages`() = runBlocking {
        val source = PagedComicSource(totalChapters = 250)
        val harness = DetailsHarness(source)
        try {
            val viewModel = harness.createViewModel(source.id, "m1")

            val failed = withTimeout(5_000) {
                viewModel.state.first {
                    it.manga != null &&
                        it.chapters.size == 100 &&
                        it.hasMoreChapters &&
                        it.chaptersError != null &&
                        !it.isLoadingMoreChapters
                }
            }
            assertTrue(failed.chaptersError is SourceException.Network)

            viewModel.retryChapters()

            val loaded = withTimeout(5_000) {
                viewModel.state.first {
                    it.chapters.size == 250 &&
                        !it.hasMoreChapters &&
                        it.chaptersError == null &&
                        !it.isLoadingMoreChapters
                }
            }
            assertEquals(250, loaded.chapters.size)
            assertEquals("250", loaded.chapters.first().number)
            assertEquals("1", loaded.chapters.last().number)
            assertEquals(listOf(0, 100, 100, 200), source.chapterRequests)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `details error messages hide raw codes and parse jargon`() {
        assertEquals(
            "加载超时，请稍后重试。",
            SourceException.Timeout().toUserMessage(),
        )
        val httpMessage = SourceException.Http(418).toUserMessage()
        assertEquals("加载失败，请稍后重试。", httpMessage)
        assertFalse(httpMessage.contains("418"))
        assertFalse(httpMessage.contains("错误码"))
        val parseMessage = SourceException.Parse().toUserMessage()
        assertFalse(parseMessage.contains("数据格式"))
    }

    @Test
    fun `details metadata exposes compact source status year alias and artist`() {
        val state = DetailsUiState(
            sourceName = "咚漫",
            manga = Manga(
                sourceId = "dongman",
                id = "m1",
                title = "标题",
                altTitle = "Alias",
                artist = "画师甲",
                status = PublicationStatus.ONGOING,
                year = 2026,
            ),
        )
        assertEquals(
            listOf("来源 咚漫", "状态 连载中", "年份 2026", "别名 Alias", "画师 画师甲"),
            state.detailMetadataItems(),
        )
    }

    @Test
    fun `metadata omits unavailable fields`() {
        val state = DetailsUiState(
            sourceName = "MangaDex",
            manga = Manga(sourceId = "mangadex", id = "m1", title = "标题"),
        )
        assertEquals(listOf("来源 MangaDex"), state.detailMetadataItems())
    }

    @Test
    fun `source without download support is exposed in details state`() = runBlocking {
        val source = PagedComicSource(totalChapters = 4, downloadSupported = false)
        val harness = DetailsHarness(source)
        try {
            val viewModel = harness.createViewModel(source.id, "m1")
            val state = withTimeout(5_000) {
                viewModel.state.first { it.manga != null && !it.chaptersLoading }
            }
            assertFalse(state.supportsDownload)
            assertTrue(DOWNLOAD_UNSUPPORTED_HINT.contains("暂不支持下载"))
        } finally {
            harness.close()
        }
    }

    private class DetailsHarness(source: ComicSource) {
        private val time = TimeProvider { 1_766_000_000_000L }
        private val database: BaimiaoDatabase = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            BaimiaoDatabase::class.java,
        ).allowMainThreadQueries().build()
        private val sourceRegistry = SourceRegistry(listOf(source))
        private val settingsRepository = SettingsRepository(FakePreferencesStore())
        private val catalogRepository = CatalogRepository(sourceRegistry)
        private val libraryRepository = LibraryRepository(
            libraryDao = database.libraryDao(),
            progressDao = database.chapterProgressDao(),
            time = time,
        )
        val readingRepository = ReadingRepository(
            database = database,
            time = time,
            zoneId = ZoneId.of("Asia/Shanghai"),
        )
        private val viewModels = mutableListOf<ViewModel>()

        fun createViewModel(sourceId: String, mangaId: String): DetailsViewModel {
            val viewModel = DetailsViewModel(
                savedStateHandle = SavedStateHandle(
                    mapOf(
                        Destinations.ARG_SOURCE_ID to sourceId,
                        Destinations.ARG_MANGA_ID to mangaId,
                    ),
                ),
                catalogRepository = catalogRepository,
                libraryRepository = libraryRepository,
                readingRepository = readingRepository,
                downloadRepository = null,
                settingsRepository = settingsRepository,
                sources = sourceRegistry,
            )
            viewModels += viewModel
            return viewModel
        }

        suspend fun close() {
            viewModels.forEach { viewModel ->
                val scope = viewModel.viewModelScope
                val job = scope.coroutineContext[Job]
                scope.cancel()
                job?.join()
            }
            viewModels.clear()
            database.close()
        }
    }

    private class PagedComicSource(
        private val totalChapters: Int,
        private val downloadSupported: Boolean = true,
    ) : ComicSource {
        override val id: String = "paged"
        override val name: String = "Paged source"
        override val description: String = "Long chapter source for tests"
        override val websiteUrl: String = "https://example.invalid"
        override val supportsLatest: Boolean = true
        override val supportsDownload: Boolean get() = downloadSupported

        val chapterRequests = mutableListOf<Int>()
        private var failedOnce = false

        private val mangaItem = Manga(
            sourceId = id,
            id = "m1",
            title = "长作品",
            author = "测试作者",
            tags = listOf("奇幻"),
        )

        private val chapters = (1..totalChapters).map { number ->
            Chapter(
                sourceId = id,
                id = "m1-c$number",
                mangaId = "m1",
                title = "第 $number 话",
                number = number.toString(),
                pageCount = 3,
            )
        }

        override suspend fun popular(limit: Int, offset: Int): MangaListPage =
            MangaListPage(emptyList(), hasMore = false, total = 0)

        override suspend fun latest(limit: Int, offset: Int): MangaListPage =
            MangaListPage(emptyList(), hasMore = false, total = 0)

        override suspend fun search(
            filters: SearchFilters,
            limit: Int,
            offset: Int,
        ): MangaListPage = MangaListPage(emptyList(), hasMore = false, total = 0)

        override suspend fun manga(mangaId: String): Manga = mangaItem

        override suspend fun chapters(
            mangaId: String,
            offset: Int,
            limit: Int,
        ): ChapterListPage {
            chapterRequests += offset
            if (offset == 100 && !failedOnce) {
                failedOnce = true
                throw SourceException.Network()
            }
            val items = chapters.drop(offset).take(limit)
            return ChapterListPage(
                items = items,
                hasMore = offset + items.size < chapters.size,
                total = chapters.size,
            )
        }

        override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> =
            emptyList()

        override suspend fun tags(): List<SourceTag> = emptyList()
    }
}
