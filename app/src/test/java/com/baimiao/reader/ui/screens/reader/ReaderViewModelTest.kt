package com.baimiao.reader.ui.screens.reader

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.download.DownloadStore
import com.baimiao.reader.data.local.BaimiaoDatabase
import com.baimiao.reader.data.local.DownloadEntity
import com.baimiao.reader.data.local.DownloadState
import com.baimiao.reader.data.preferences.SettingsRepository
import com.baimiao.reader.data.repository.CatalogRepository
import com.baimiao.reader.data.repository.DownloadRepository
import com.baimiao.reader.data.repository.ReadingRepository
import com.baimiao.reader.data.source.SourceRegistry
import com.baimiao.reader.testutil.FakeComicSource
import com.baimiao.reader.testutil.MainDispatcherRule
import com.baimiao.reader.testutil.FakePreferencesStore
import com.baimiao.reader.ui.navigation.Destinations
import java.io.File
import kotlinx.coroutines.delay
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
class ReaderViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private lateinit var context: Context
    private lateinit var database: BaimiaoDatabase
    private lateinit var source: FakeComicSource
    private lateinit var catalogRepository: CatalogRepository
    private lateinit var readingRepository: ReadingRepository
    private lateinit var downloadRepository: DownloadRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var downloadStore: DownloadStore
    private val now = 1_766_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = androidx.room.Room.inMemoryDatabaseBuilder(context, BaimiaoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        source = FakeComicSource()
        catalogRepository = CatalogRepository(SourceRegistry(listOf(source)))
        readingRepository = ReadingRepository(
            database = database,
            time = TimeProvider { now },
        )
        downloadStore = DownloadStore(context)
        downloadStore.clearAll()
        settingsRepository = SettingsRepository(FakePreferencesStore())
        runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(context) }
        downloadRepository = DownloadRepository(
            context = context,
            dao = database.downloadDao(),
            store = downloadStore,
            settingsRepository = settingsRepository,
            workManager = WorkManager.getInstance(context),
            time = TimeProvider { now },
        )
    }

    @After
    fun tearDown() {
        database.close()
        downloadStore.clearAll()
    }

    private fun createViewModel(chapterId: String = "m1-c2"): ReaderViewModel {
        val handle = SavedStateHandle(
            mapOf(
                Destinations.ARG_SOURCE_ID to "fake",
                Destinations.ARG_MANGA_ID to "m1",
                Destinations.ARG_CHAPTER_ID to chapterId,
            ),
        )
        return ReaderViewModel(
            savedStateHandle = handle,
            catalogRepository = catalogRepository,
            readingRepository = readingRepository,
            downloadRepository = downloadRepository,
            settingsRepository = settingsRepository,
        )
    }

    @Test
    fun `opens current chapter and restores exact page`() = runBlocking {
        val manga = source.mangaList.first()
        val chapter = source.chapterList.first { it.id == "m1-c2" }
        readingRepository.saveProgress(manga, chapter, pageIndex = 1, pageCount = 3)

        val viewModel = createViewModel()
        val state = withTimeout(5_000) {
            viewModel.state.first { it.pages.isNotEmpty() && !it.isLoading }
        }

        assertEquals("m1-c2", state.currentChapter?.id)
        assertEquals(1, state.currentPage)
        assertEquals(3, state.pages.size)
        assertEquals(1, state.chapterIndex)
        assertFalse(state.isLocal)
    }

    @Test
    fun `page changes persist completion and dedupe writes`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.pages.isNotEmpty() } }

        viewModel.onPageChanged(2)
        withTimeout(5_000) {
            var progress: com.baimiao.reader.data.local.ChapterProgressEntity? = null
            while (progress?.completed != true) {
                progress = database.chapterProgressDao().find("fake", "m1-c2")
                delay(20)
            }
        }
        viewModel.onPageChanged(2)
        val progress = database.chapterProgressDao().find("fake", "m1-c2")!!
        assertTrue(progress.completed)
        assertEquals(2, progress.pageIndex)
    }

    @Test
    fun `next and previous chapter navigation works`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.pages.isNotEmpty() } }

        viewModel.nextChapter()
        val next = withTimeout(5_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c3" && it.pages.isNotEmpty() }
        }
        assertEquals(2, next.chapterIndex)

        viewModel.previousChapter()
        val previous = withTimeout(5_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c2" && it.pages.isNotEmpty() }
        }
        assertEquals(1, previous.chapterIndex)
    }

    @Test
    fun `failed chapter switch can be retried after network recovers`() = runBlocking {
        val viewModel = createViewModel()
        withTimeout(5_000) { viewModel.state.first { it.pages.isNotEmpty() } }
        source.failure = com.baimiao.reader.core.model.SourceException.Network()

        viewModel.nextChapter()
        val failed = withTimeout(5_000) {
            viewModel.state.first { it.error != null && it.currentChapter?.id == "m1-c2" }
        }
        assertTrue(failed.error != null)

        source.failure = null
        viewModel.retry()
        val recovered = withTimeout(5_000) {
            viewModel.state.first { it.currentChapter?.id == "m1-c3" && it.error == null && it.pages.isNotEmpty() }
        }
        assertEquals("m1-c3", recovered.currentChapter?.id)
    }

    @Test
    fun `downloaded chapter is preferred and marked local`() = runBlocking {
        val chapter = source.chapterList.first { it.id == "m1-c2" }
        val directory = downloadStore.chapterDirectory("fake", "m1", chapter.id)
        directory.mkdirs()
        val files = (0 until 3).map { index ->
            val name = downloadStore.pageFileName(index, "jpg")
            File(directory, name).writeBytes(byteArrayOf(1, 2, 3))
            name
        }
        database.downloadDao().upsert(
            DownloadEntity(
                sourceId = "fake",
                chapterId = chapter.id,
                mangaId = "m1",
                mangaTitle = "山月记",
                chapterTitle = chapter.title,
                chapterNumber = chapter.number,
                coverUrl = null,
                pageCount = 3,
                downloadedPages = 3,
                bytes = 9,
                pageFiles = files,
                state = DownloadState.COMPLETED.name,
                createdAt = now,
                updatedAt = now,
            ),
        )

        val viewModel = createViewModel()
        val state = withTimeout(5_000) {
            viewModel.state.first { it.pages.isNotEmpty() && it.isLocal }
        }

        assertTrue(state.isLocal)
        assertEquals(3, state.pages.size)
        assertTrue(state.pages.all { it.imageUrl.startsWith("file:") })
    }
}
